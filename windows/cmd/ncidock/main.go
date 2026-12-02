// NCI Dock para Windows (beta): servicio en segundo plano que habla con el teléfono por la red local y un panel
// local en el navegador para emparejar y configurar. Ver docs/WINDOWS.md.
package main

import (
	"encoding/json"
	"flag"
	"fmt"
	"net"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"

	"ncidock/internal/app"
	"ncidock/internal/i18n"
	"ncidock/internal/mdns"
	"ncidock/internal/paths"
	"ncidock/internal/registry"
	"ncidock/internal/server"
	"ncidock/internal/sysinfo"
	"ncidock/internal/web"
	"ncidock/internal/wire"
)

// Los fija scripts/build-windows.sh con -ldflags -X.
var (
	version   = "0.0.0-dev"
	updateURL = "" // dirección del update.json de la publicación; vacía = sin aviso de actualizaciones
)

const panelPort = 47421

type logger struct {
	mu sync.Mutex
	f  *os.File
}

func (l *logger) printf(format string, args ...any) {
	l.mu.Lock()
	defer l.mu.Unlock()
	if l.f == nil {
		return
	}
	if st, err := l.f.Stat(); err == nil && st.Size() > 512*1024 { // registro acotado: una copia anterior y nada más
		l.f.Close()
		_ = os.Rename(l.f.Name(), l.f.Name()+".1")
		l.f, _ = os.OpenFile(l.f.Name(), os.O_CREATE|os.O_WRONLY|os.O_APPEND, 0o600)
	}
	fmt.Fprintf(l.f, "%s %s\n", time.Now().UTC().Format(time.RFC3339), fmt.Sprintf(format, args...))
}

func localIPs() []net.IP {
	var out, other []net.IP
	ifs, _ := net.Interfaces()
	for _, in := range ifs {
		if in.Flags&net.FlagUp == 0 || in.Flags&net.FlagLoopback != 0 {
			continue
		}
		addrs, _ := in.Addrs()
		for _, a := range addrs {
			if ipn, ok := a.(*net.IPNet); ok && ipn.IP.To4() != nil {
				if ipn.IP.IsPrivate() {
					out = append(out, ipn.IP)
				} else if ipn.IP.IsLinkLocalUnicast() {
					other = append(other, ipn.IP)
				}
			}
		}
	}
	return append(out, other...)
}

type panelInfo struct {
	Port  int    `json:"port"`
	Token string `json:"token"`
}

func main() {
	noBrowser := flag.Bool("no-browser", false, "no abrir el panel en el navegador al arrancar")
	port := flag.Int("port", wire.DefaultPort, "puerto del teléfono (red local)")
	flag.Parse()

	dir := paths.Dir()
	_ = os.MkdirAll(dir, 0o700)
	lf, _ := os.OpenFile(filepath.Join(dir, "ncidock.log"), os.O_CREATE|os.O_WRONLY|os.O_APPEND, 0o600)
	lg := &logger{f: lf}
	logf := lg.printf

	// Una sola copia: si el puerto del panel está ocupado, se abre el panel de la que ya está en marcha.
	cat := i18n.Embedded()
	reg, err := registry.Open(filepath.Join(dir, "registry.bin"))
	if err != nil {
		logf("no se pudo abrir el registro: %v", err)
		fatal(err.Error())
	}
	exe, _ := os.Executable()
	hookExe := filepath.Join(filepath.Dir(exe), "ncidock-hook"+exeSuffix())
	a := app.New(version, reg, sysinfo.NewSystem(), cat, hookExe)
	a.Log = logf
	a.Hub.Log = logf

	manifest := updateURL
	panel := web.New(a, web.Extras{AutoStart: autoStartEnabled, SetAutoStart: setAutoStart, Quit: func() { os.Exit(0) }, OpenFolder: openFolder,
		Downloads: downloadsDir, IPs: localIPs, Port: *port, ManifestURL: manifest})
	if err := panel.Listen(panelPort); err != nil {
		if b, rerr := os.ReadFile(filepath.Join(dir, "panel.json")); rerr == nil {
			var pi panelInfo
			if json.Unmarshal(b, &pi) == nil {
				openURL(fmt.Sprintf("http://127.0.0.1:%d/?k=%s", pi.Port, pi.Token))
			}
		}
		return
	}
	pj, _ := json.Marshal(panelInfo{Port: panelPort, Token: panel.Token})
	_ = os.WriteFile(filepath.Join(dir, "panel.json"), pj, 0o600)

	srv := &server.Server{Reg: reg, Backend: a, MacName: a.Sys.Name, Log: logf, OnPeers: a.Changed,
		Say: func(lang, text string) string { return cat.T(lang, text) }}
	a.Srv = srv
	if err := srv.Listen(fmt.Sprintf(":%d", *port)); err != nil {
		logf("no se pudo abrir el puerto %d: %v", *port, err)
	} else {
		logf("listener ready port=%d version=%s", *port, version)
	}
	startHooks(a, dir, logf)

	host := sanitizeHost(a.Sys.Name())
	stopMDNS := make(chan struct{})
	go func() {
		if os.Getenv("NCIDOCK_NO_MDNS") != "" { // redes donde el multidifusión molesta, y pruebas
			return
		}
		svc := mdns.Service{Instance: a.Sys.Name(), Service: wire.ServiceType, Port: *port, Host: host, IPs: localIPs}
		if err := svc.Run(stopMDNS); err != nil {
			logf("mdns: %v", err) // sin anuncio, el teléfono sigue conectando por la dirección guardada
		}
	}()
	stop := make(chan struct{})
	go a.Run(stop)
	go func() {
		time.Sleep(30 * time.Second)
		for {
			if a.Settings().UpdateChecks {
				panel.CheckUpdate(systemLang())
			}
			time.Sleep(12 * time.Hour)
		}
	}()

	if !*noBrowser {
		openURL(panel.URL())
	}
	logf("panel %s", panel.Addr())
	select {} // el programa vive hasta que se cierra desde el panel o con el administrador de tareas
}

func sanitizeHost(n string) string {
	var b strings.Builder
	for _, r := range strings.ToLower(n) {
		switch {
		case r >= 'a' && r <= 'z', r >= '0' && r <= '9', r == '-':
			b.WriteRune(r)
		default:
			b.WriteRune('-')
		}
	}
	if b.Len() == 0 {
		return "pc"
	}
	return b.String()
}
