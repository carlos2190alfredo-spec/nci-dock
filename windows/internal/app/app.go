// Package app une las piezas: construye la instantánea que ve el teléfono y atiende sus órdenes.
package app

import (
	"encoding/json"
	"os"
	"path/filepath"
	"sync"
	"time"

	"ncidock/internal/agents"
	"ncidock/internal/hooks"
	"ncidock/internal/i18n"
	"ncidock/internal/paths"
	"ncidock/internal/registry"
	"ncidock/internal/server"
	"ncidock/internal/sysinfo"
	"ncidock/internal/timers"
	"ncidock/internal/wire"
)

// Settings son los ajustes del programa de Windows (en %LOCALAPPDATA%\NCIDock\settings.json).
type Settings struct {
	ClaudeDockDecisions bool   `json:"claudeDockDecisions"` // responder a Claude desde el dock
	CodexHold           bool   `json:"codexHold"`           // retener los avisos de Codex para el dock
	PowerAllowed        bool   `json:"powerAllowed"`        // suspender, reiniciar y apagar desde el teléfono
	UpdateChecks        bool   `json:"updateChecks"`
	PhoneLang           string `json:"phoneLang"`
	SetupDone           bool   `json:"setupDone"`
}

func DefaultSettings() Settings { return Settings{ClaudeDockDecisions: true, UpdateChecks: true} }

type App struct {
	Version string
	Reg     *registry.Registry
	Hub     *agents.Hub
	Timers  *timers.Service
	Sys     sysinfo.System
	Cat     *i18n.Catalog
	Hooks   *hooks.Installer
	Srv     *server.Server
	Log     func(format string, args ...any)

	mu        sync.Mutex
	set       Settings
	seq       int
	cpuHist   []float64
	last      sysinfo.Reading
	lastRead  float64
	awake     bool
	notify    chan struct{}
	updateMsg func() (string, string) // versión nueva y notas, si las hay
}

func settingsPath() string { return filepath.Join(paths.Dir(), "settings.json") }

func New(version string, reg *registry.Registry, sys sysinfo.System, cat *i18n.Catalog, hookExe string) *App {
	a := &App{Version: version, Reg: reg, Sys: sys, Cat: cat, Hub: agents.NewHub(), Timers: timers.New(), Hooks: hooks.New(hookExe),
		set: DefaultSettings(), notify: make(chan struct{}, 1)}
	if b, err := os.ReadFile(settingsPath()); err == nil {
		_ = json.Unmarshal(b, &a.set)
	}
	a.Hub.Say = func(t string, args ...any) string { return a.Cat.T(a.PhoneLang(), t, args...) }
	a.Hub.Settings = func() agents.Settings {
		s := a.Settings()
		return agents.Settings{ClaudeDockDecisions: s.ClaudeDockDecisions, CodexHold: s.CodexHold}
	}
	a.Hub.OnChange = a.Changed
	a.Timers.OnChange = a.Changed
	reg.OnRevoke = func(id string) {
		if a.Srv != nil {
			a.Srv.Disconnect(id)
		}
	}
	return a
}

func (a *App) logf(f string, args ...any) {
	if a.Log != nil {
		a.Log(f, args...)
	}
}

func (a *App) Settings() Settings { a.mu.Lock(); defer a.mu.Unlock(); return a.set }

func (a *App) Update(f func(*Settings)) error {
	a.mu.Lock()
	f(&a.set)
	b, _ := json.MarshalIndent(a.set, "", "  ")
	a.mu.Unlock()
	if err := os.MkdirAll(paths.Dir(), 0o700); err != nil {
		return err
	}
	if err := os.WriteFile(settingsPath(), b, 0o600); err != nil {
		return err
	}
	a.Changed()
	return nil
}

// PhoneLang: idioma del último teléfono conectado (o el guardado).
func (a *App) PhoneLang() string {
	if a.Srv != nil {
		if l := a.Srv.PhoneLang(); l != "" {
			return l
		}
	}
	return a.Settings().PhoneLang
}

func (a *App) tr(key string, args ...any) string { return a.Cat.T(a.PhoneLang(), key, args...) }

// Changed avisa de que algo visible cambió; se agrupan ráfagas de eventos.
func (a *App) Changed() {
	select {
	case a.notify <- struct{}{}:
	default:
	}
}

// Run atiende los avisos de cambio, mide el equipo y cierra temporizadores. Se ejecuta hasta que se cierra el programa.
func (a *App) Run(stop <-chan struct{}) {
	tick := time.NewTicker(time.Second)
	defer tick.Stop()
	slow := time.NewTicker(30 * time.Second)
	defer slow.Stop()
	for {
		select {
		case <-stop:
			return
		case <-a.notify:
			time.Sleep(100 * time.Millisecond) // agrupa ráfagas
			select {
			case <-a.notify:
			default:
			}
			a.mu.Lock()
			a.seq++
			a.mu.Unlock()
			if a.Srv != nil {
				a.Srv.BroadcastSnapshot()
			}
		case <-tick.C:
			a.Timers.Tick()
			if a.Srv != nil && len(a.Srv.ConnectedDevices()) > 0 && int(time.Now().Unix())%2 == 0 {
				a.sample()
				a.Changed()
			}
		case <-slow.C:
			a.Hub.Sweep()
			if a.Srv != nil {
				a.Srv.EnforceTrust()
			}
		}
	}
}

func (a *App) sample() {
	r := a.Sys.Sample()
	a.mu.Lock()
	a.last, a.lastRead = r, registry.Now()
	a.cpuHist = append(a.cpuHist, r.CPUPercent)
	if len(a.cpuHist) > 60 {
		a.cpuHist = a.cpuHist[len(a.cpuHist)-60:]
	}
	a.mu.Unlock()
}

func (a *App) Snapshot() wire.Snapshot {
	if a.lastRead == 0 {
		a.sample()
	}
	a.mu.Lock()
	r, readAt, seq, awake := a.last, a.lastRead, a.seq, a.awake
	hist := append([]float64{}, a.cpuHist...)
	a.mu.Unlock()
	ags, reqs := a.Hub.Snapshot()
	hs := a.Hooks.Status()
	integ := []wire.Integration{
		a.integration("claude", "Claude Code", hs.Claude),
		a.integration("codex", "Codex", hs.Codex),
		{ID: "metrics", Name: a.tr("Métricas del equipo"), Status: "connected", Note: a.tr("Procesador, memoria, batería y disco")},
	}
	snap := wire.Snapshot{Seq: seq, ServerTime: registry.Now(), MacName: a.Sys.Name(), MacState: "awake", Agents: ags, Requests: reqs,
		Metrics: sysinfo.Metrics(r, readAt), Timers: a.Timers.Snapshot(), Integrations: integ, HelperVersion: a.Version + "-windows-beta"}
	sys := &wire.SystemInfo{Cores: []float64{}, CPUHistory: hist, NetHistory: []float64{}, DiskFreeGB: r.DiskFreeGB, DiskTotalGB: r.DiskTotalGB,
		MemAppGB: r.MemUsedGB, MemTotalGB: r.MemTotalGB}
	snap.System = sys
	snap.Controls = &wire.ControlState{MediaKeysAllowed: true}
	snap.Actions = []wire.DockAction{{ID: "lock", Kind: "lock", Title: a.tr("Bloquear pantalla")}, {ID: "mute", Kind: "mute", Title: a.tr("Silenciar equipo")}}
	snap.Remote = &wire.RemoteState{}
	snap.KeepAwake = wire.Bool(awake)
	if d := a.Reg.Current(); d != nil && d.TrustedUntil != nil {
		snap.TrustUntil = d.TrustedUntil
	}
	snap.AllowBypass = wire.Bool(false)
	return snap
}

func (a *App) integration(id, name string, installed bool) wire.Integration {
	if installed {
		return wire.Integration{ID: id, Name: name, Status: "connected", Note: a.tr("Hooks instalados")}
	}
	return wire.Integration{ID: id, Name: name, Status: "needsSetup", Note: a.tr("Instala los hooks desde el panel de NCI Dock")}
}

// Handle atiende la lista cerrada de órdenes del teléfono. Cualquier otra se ignora.
func (a *App) Handle(c wire.ClientCommand, reply func(wire.ServerMessage)) {
	switch c.Type {
	case "snapshot":
		if c.Lang != "" {
			lang := wire.Truncated(c.Lang, 8)
			if lang != a.Settings().PhoneLang {
				_ = a.Update(func(s *Settings) { s.PhoneLang = lang })
			}
		}
		a.sample()
		s := a.Snapshot()
		reply(wire.ServerMessage{Type: "snapshot", Snapshot: &s})
	case "ping":
		reply(wire.ServerMessage{Type: "pong"})
	case "history":
		h := []wire.DecisionRecord{}
		reply(wire.ServerMessage{Type: "history", History: &h})
	case "apps":
		e := []struct{}{}
		reply(wire.ServerMessage{Type: "apps", Apps: &e})
	case "installed":
		e := []struct{}{}
		reply(wire.ServerMessage{Type: "installed", Installed: &e})
	case "decision":
		if c.RequestID == "" || (c.Decision != "allow" && c.Decision != "deny") {
			return
		}
		m := wire.Ack(false, "")
		m.RequestID = c.RequestID
		switch a.Hub.Decide(c.RequestID, c.Decision == "allow", "") {
		case agents.Sent:
			ok := true
			m.OK = &ok
			if c.Decision == "allow" {
				m.Message = a.tr("Aprobación entregada al agente")
			} else {
				m.Message = a.tr("Rechazo entregado al agente")
			}
		case agents.NotDecidable:
			m.Message = a.tr("Esta solicitud ya no admite respuesta desde el dock. Contesta en la app.")
		default:
			m.Message = a.tr("La solicitud ya fue resuelta.")
		}
		reply(m)
	case "answer":
		if c.RequestID == "" || c.Answers == nil {
			return
		}
		m := wire.Ack(false, "")
		m.RequestID = c.RequestID
		switch a.Hub.Answer(c.RequestID, c.Answers) {
		case agents.Sent:
			ok := true
			m.OK, m.Message = &ok, a.tr("Respuesta entregada a Claude")
		case agents.NotDecidable:
			m.Message = a.tr("Esta pregunta ya no admite respuesta desde el dock. Contesta en la app.")
		default:
			m.Message = a.tr("La pregunta ya fue resuelta.")
		}
		reply(m)
	case "dismiss":
		if c.Op == "agent" && c.ActionID != "" {
			if why := a.Hub.Dismiss(c.ActionID); why != "" {
				reply(wire.Ack(false, why))
			}
		}
	case "timer":
		a.Timers.Command(c.TimerAction, c.TimerID, c.Minutes, c.Label, c.AlertOn)
	case "mediakey":
		a.Sys.MediaKey(c.Key)
	case "volume":
		reply(wire.Ack(false, a.tr("En Windows el volumen se cambia con los botones + y −, no con la barra.")))
	case "mute":
		a.Sys.MediaKey("mute")
	case "action":
		switch c.ActionID {
		case "lock":
			if err := a.Sys.LockScreen(); err != nil {
				reply(wire.Ack(false, a.tr("No se pudo completar la acción.")))
			}
		case "mute":
			a.Sys.MediaKey("mute")
		}
	case "power":
		if !a.Settings().PowerAllowed {
			reply(wire.Ack(false, a.tr("Actívalo antes en el panel de NCI Dock del equipo.")))
			return
		}
		if c.Op == "sleep" || c.Op == "restart" || c.Op == "shutdown" {
			a.logf("power %s from dock", c.Op)
			if err := a.Sys.Power(c.Op); err != nil {
				reply(wire.Ack(false, a.tr("No se pudo completar la acción.")))
			}
		}
	case "keepawake":
		on := c.Level != nil && *c.Level == 1
		a.mu.Lock()
		a.awake = on
		a.mu.Unlock()
		a.Sys.KeepAwake(on)
		a.Changed()
	case "renew":
		reply(wire.Ack(true, a.tr("Autoriza en el equipo desde el panel de NCI Dock")))
	case "usage", "join", "open", "launch", "session", "remote", "context", "skip", "seek", "appcmd":
		// Funciones del Mac que esta beta de Windows todavía no incluye.
		if c.Type == "session" || c.Type == "open" || c.Type == "remote" || c.Type == "appcmd" || c.Type == "launch" {
			reply(wire.Ack(false, a.tr("Esta función todavía no está en la versión de Windows.")))
		}
	}
}
