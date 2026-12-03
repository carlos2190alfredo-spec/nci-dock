// Package web es el panel local de NCI Dock: se abre en el navegador de este equipo, solo escucha en 127.0.0.1 y
// protege cada acción con un código aleatorio de cada ejecución, con la comprobación del encabezado Host y con
// un encabezado propio (para que una página web cualquiera no pueda accionarlo).
package web

import (
	"crypto/subtle"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"net"
	"net/http"
	"strings"
	"sync"
	"time"

	"ncidock/internal/app"
	"ncidock/internal/dockcrypto"
	"ncidock/internal/i18n"
	"ncidock/internal/qr"
	"ncidock/internal/registry"
	"ncidock/internal/update"
)

// Extras son las funciones que dependen del sistema y las aporta el programa principal.
type Extras struct {
	AutoStart    func() bool
	SetAutoStart func(on bool) error
	Quit         func()
	OpenFolder   func(path string)
	Downloads    func() string
	IPs          func() []net.IP
	Port         int
	ManifestURL  string
}

type Panel struct {
	App    *app.App
	X      Extras
	Token  string
	ln     net.Listener
	mu     sync.Mutex
	newer  *update.Info
	status string
}

func New(a *app.App, x Extras) *Panel {
	return &Panel{App: a, X: x, Token: hex.EncodeToString(dockcrypto.RandomBytes(24))}
}

// Listen abre el puerto local. Si 'port' está ocupado devuelve error: hay otra copia en marcha.
func (p *Panel) Listen(port int) error {
	ln, err := net.Listen("tcp", fmt.Sprintf("127.0.0.1:%d", port))
	if err != nil {
		return err
	}
	p.ln = ln
	srv := &http.Server{Handler: p, ReadHeaderTimeout: 5 * time.Second, ReadTimeout: 15 * time.Second, WriteTimeout: 30 * time.Second}
	go srv.Serve(ln)
	return nil
}

func (p *Panel) Addr() string { return p.ln.Addr().String() }
func (p *Panel) URL() string  { return "http://" + p.Addr() + "/?k=" + p.Token }

func (p *Panel) authorized(r *http.Request) bool {
	host := r.Host
	h, _, err := net.SplitHostPort(host)
	if err != nil {
		h = host
	}
	if h != "127.0.0.1" && h != "localhost" { // protege contra DNS rebinding
		return false
	}
	if o := r.Header.Get("Origin"); o != "" && o != "http://"+r.Host {
		return false
	}
	if k := r.URL.Query().Get("k"); k != "" && subtle.ConstantTimeCompare([]byte(k), []byte(p.Token)) == 1 {
		return true
	}
	c, err := r.Cookie("ncidock")
	return err == nil && subtle.ConstantTimeCompare([]byte(c.Value), []byte(p.Token)) == 1
}

func (p *Panel) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	if !p.authorized(r) {
		http.Error(w, "No autorizado / Unauthorized", http.StatusForbidden)
		return
	}
	w.Header().Set("Cache-Control", "no-store")
	w.Header().Set("X-Content-Type-Options", "nosniff")
	w.Header().Set("Content-Security-Policy", "default-src 'self'; img-src 'self' data:; style-src 'unsafe-inline'; script-src 'unsafe-inline'; frame-ancestors 'none'")
	if r.Method == http.MethodGet && r.URL.Path == "/" {
		http.SetCookie(w, &http.Cookie{Name: "ncidock", Value: p.Token, Path: "/", HttpOnly: true, SameSite: http.SameSiteStrictMode})
		w.Header().Set("Content-Type", "text/html; charset=utf-8")
		fmt.Fprint(w, pageHTML)
		return
	}
	if !strings.HasPrefix(r.URL.Path, "/api/") || r.Header.Get("X-NCI") != "1" {
		http.NotFound(w, r)
		return
	}
	lang := acceptLang(r.Header.Get("Accept-Language"))
	switch {
	case r.Method == http.MethodGet && r.URL.Path == "/api/state":
		p.writeJSON(w, p.state(lang))
	case r.Method == http.MethodPost:
		p.action(w, r, lang)
	default:
		http.NotFound(w, r)
	}
}

func acceptLang(h string) string {
	for _, part := range strings.Split(h, ",") {
		if c := i18n.Code(strings.SplitN(strings.TrimSpace(part), ";", 2)[0]); c != "" {
			return c
		}
	}
	return "en"
}

func (p *Panel) writeJSON(w http.ResponseWriter, v any) {
	w.Header().Set("Content-Type", "application/json; charset=utf-8")
	_ = json.NewEncoder(w).Encode(v)
}

func (p *Panel) t(lang, key string, args ...any) string { return p.App.Cat.T(lang, key, args...) }

// panelKeys son los textos de la página (la página los pide traducidos con /api/state).
var panelKeys = []string{
	i18n.Mark("NCI Dock para Windows"), i18n.Mark("Beta: sin probar todavía en un equipo real."),
	i18n.Mark("1 · Instala la app en el teléfono"), i18n.Mark("2 · Empareja el teléfono"),
	i18n.Mark("3 · Conecta Claude Code y Codex"), i18n.Mark("4 · Ajustes"),
	i18n.Mark("Escanea este código con la cámara del teléfono, descarga el archivo y ábrelo. Si Android lo pide, permite instalar desde esa fuente."),
	i18n.Mark("Descarga el archivo .apk de la última versión desde la página de descargas del proyecto y ábrelo en el teléfono."),
	i18n.Mark("Abre NCI Dock en el teléfono, toca «Escanear código QR» y apunta al código. El teléfono y el equipo deben estar en la misma red Wi‑Fi."),
	i18n.Mark("Mostrar el código"), i18n.Mark("Código manual:"), i18n.Mark("Válido 5 minutos y 5 intentos. Funciona solo en la red local."),
	i18n.Mark("Dirección del equipo:"), i18n.Mark("Sin teléfono emparejado."), i18n.Mark("Teléfono emparejado: "), i18n.Mark("Conectado ahora"), i18n.Mark("Sin conexión ahora"),
	i18n.Mark("Permiso válido hasta: "), i18n.Mark("Autorizar 5 días más"), i18n.Mark("Bloquear el teléfono ahora"), i18n.Mark("Olvidar el teléfono"),
	i18n.Mark("Claude Code: instalar hooks"), i18n.Mark("Claude Code: quitar hooks"), i18n.Mark("Codex: instalar hooks"), i18n.Mark("Codex: quitar hooks"),
	i18n.Mark("Se hace una copia antes de modificar la configuración y no se tocan tus hooks. Las sesiones ya abiertas hay que reiniciarlas. En Codex, además, confía en los hooks de NCI Dock en Ajustes › Hooks."),
	i18n.Mark("Responder a Claude desde el dock"), i18n.Mark("Retener los avisos de Codex para decidirlos en el dock"),
	i18n.Mark("Permitir suspender, reiniciar y apagar el equipo desde el teléfono"), i18n.Mark("Abrir NCI Dock al iniciar sesión en Windows"),
	i18n.Mark("Buscar actualizaciones automáticamente"), i18n.Mark("Buscar actualizaciones ahora"), i18n.Mark("Hay una versión nueva: "), i18n.Mark("Descargar"),
	i18n.Mark("Tienes la versión más reciente."), i18n.Mark("Descargada y verificada en Descargas."), i18n.Mark("Cerrar NCI Dock"),
	i18n.Mark("Cancelar"), i18n.Mark("Listo"), i18n.Mark("No se pudo completar la acción."),
	i18n.Mark("Versión"), i18n.Mark("Esta compilación no tiene una dirección de actualizaciones."),
	i18n.Mark("Funciones que todavía no están en Windows: control remoto del ratón y teclado, apps abiertas, límites de uso, actividad de ChatGPT, USB y Bluetooth."),
}

func (p *Panel) state(lang string) map[string]any {
	a := p.App
	s := a.Settings()
	dev := a.Reg.Current()
	var paired map[string]any
	if dev != nil {
		paired = map[string]any{"name": dev.Name, "trusted": dev.Trusted(registry.Now()), "until": dev.TrustedUntil}
	}
	connected := false
	if a.Srv != nil {
		connected = len(a.Srv.ConnectedDevices()) > 0
	}
	hs := a.Hooks.Status()
	var ips []string
	for _, ip := range p.X.IPs() {
		ips = append(ips, ip.String())
	}
	strs := map[string]string{}
	for _, k := range panelKeys {
		strs[k] = p.t(lang, k)
	}
	p.mu.Lock()
	newer, status := p.newer, p.status
	p.mu.Unlock()
	st := map[string]any{"strings": strs, "version": a.Version, "paired": paired, "connected": connected,
		"hooks": map[string]bool{"claude": hs.Claude, "codex": hs.Codex}, "settings": s, "autostart": p.X.AutoStart(),
		"ips": ips, "port": p.X.Port, "fingerprint": a.Reg.Fingerprint(), "updateConfigured": p.X.ManifestURL != "", "updateStatus": status}
	if newer != nil {
		st["newer"] = map[string]string{"version": newer.Version, "notes": newer.Notes}
	}
	if p.X.ManifestURL != "" {
		st["apkURL"] = apkURL(p.X.ManifestURL)
		if q, err := qr.Encode(apkURL(p.X.ManifestURL)); err == nil {
			st["apkQR"] = qr.SVG(q, 4)
		}
	}
	return st
}

func apkURL(manifest string) string {
	if strings.HasSuffix(manifest, "update.json") {
		return strings.TrimSuffix(manifest, "update.json") + "NCI-Dock-android.apk"
	}
	return ""
}

func (p *Panel) fail(w http.ResponseWriter, lang string, err error) {
	p.App.Log("panel: %v", err)
	w.WriteHeader(http.StatusInternalServerError)
	p.writeJSON(w, map[string]string{"error": p.t(lang, "No se pudo completar la acción.")})
}

func (p *Panel) action(w http.ResponseWriter, r *http.Request, lang string) {
	a := p.App
	var body struct {
		Agent string `json:"agent"`
		Key   string `json:"key"`
		Value bool   `json:"value"`
		On    bool   `json:"on"`
	}
	_ = json.NewDecoder(http.MaxBytesReader(w, r.Body, 4096)).Decode(&body)
	ok := func() { p.writeJSON(w, map[string]bool{"ok": true}) }
	switch r.URL.Path {
	case "/api/pair/new":
		o := a.Reg.NewOffer(300)
		token := dockcrypto.Base32Encode(o.Token)
		ips := p.X.IPs()
		host := "?"
		if len(ips) > 0 {
			host = ips[0].String()
		}
		name := strings.ReplaceAll(strings.ReplaceAll(a.Sys.Name(), " ", "%20"), "&", "")
		payload := fmt.Sprintf("ncidock://pair?v=1&h=%s&p=%d&t=%s&f=%s&n=%s", host, p.X.Port, token, a.Reg.Fingerprint(), name)
		m, err := qr.Encode(payload)
		if err != nil {
			p.fail(w, lang, err)
			return
		}
		p.writeJSON(w, map[string]string{"svg": qr.SVG(m, 5), "code": dockcrypto.Base32Grouped(token)})
	case "/api/pair/cancel":
		a.Reg.CancelOffer()
		ok()
	case "/api/authorize":
		if d := a.Reg.Current(); d != nil {
			_ = a.Reg.Authorize(d.ID)
			a.Changed()
		}
		ok()
	case "/api/lock":
		if d := a.Reg.Current(); d != nil {
			_ = a.Reg.LockNow(d.ID)
			a.Srv.EnforceTrust()
		}
		ok()
	case "/api/revoke":
		if d := a.Reg.Current(); d != nil {
			_ = a.Reg.Revoke(d.ID)
			a.Changed()
		}
		ok()
	case "/api/hooks":
		var err error
		switch {
		case body.Agent == "claude" && body.On:
			err = a.Hooks.InstallClaude()
		case body.Agent == "claude":
			err = a.Hooks.UninstallClaude()
		case body.Agent == "codex" && body.On:
			err = a.Hooks.InstallCodex()
		case body.Agent == "codex":
			err = a.Hooks.UninstallCodex()
		}
		if err != nil {
			p.fail(w, lang, err)
			return
		}
		a.Changed()
		ok()
	case "/api/settings":
		set := func(f func(*app.Settings)) { _ = a.Update(f) }
		switch body.Key {
		case "claudeDockDecisions":
			set(func(s *app.Settings) { s.ClaudeDockDecisions = body.Value })
		case "codexHold":
			set(func(s *app.Settings) { s.CodexHold = body.Value })
		case "powerAllowed":
			set(func(s *app.Settings) { s.PowerAllowed = body.Value })
		case "updateChecks":
			set(func(s *app.Settings) { s.UpdateChecks = body.Value })
		case "setupDone":
			set(func(s *app.Settings) { s.SetupDone = body.Value })
		case "autostart":
			if err := p.X.SetAutoStart(body.Value); err != nil {
				p.fail(w, lang, err)
				return
			}
		}
		ok()
	case "/api/update/check":
		p.CheckUpdate(lang)
		ok()
	case "/api/update/download":
		p.mu.Lock()
		n := p.newer
		p.mu.Unlock()
		if n == nil {
			ok()
			return
		}
		b, err := update.Download(n, a.Version)
		if err != nil {
			p.fail(w, lang, err)
			return
		}
		dest := p.X.Downloads() + `/NCIDock-` + n.Version + `-windows.zip`
		if err := writeFile(dest, b); err != nil {
			p.fail(w, lang, err)
			return
		}
		p.mu.Lock()
		p.status = p.t(lang, "Descargada y verificada en Descargas.")
		p.mu.Unlock()
		p.X.OpenFolder(dest)
		ok()
	case "/api/quit":
		ok()
		go func() { time.Sleep(200 * time.Millisecond); p.X.Quit() }()
	default:
		http.NotFound(w, r)
	}
}

// CheckUpdate consulta el update.json de la publicación (si el programa trae una dirección).
func (p *Panel) CheckUpdate(lang string) {
	if p.X.ManifestURL == "" {
		return
	}
	info, err := update.Check(p.X.ManifestURL, p.App.Version, lang)
	p.mu.Lock()
	defer p.mu.Unlock()
	switch {
	case err != nil:
		p.status = p.t(lang, "No se pudo completar la acción.")
	case info != nil:
		p.newer, p.status = info, ""
	default:
		p.newer, p.status = nil, p.t(lang, "Tienes la versión más reciente.")
	}
}
