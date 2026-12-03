// Package hookipc comunica ncidock-hook (lo lanzan Claude Code y Codex) con la app. Usa un puerto de este mismo
// equipo (127.0.0.1) protegido con un código aleatorio que solo está en un archivo del usuario: nada sale del equipo.
package hookipc

import (
	"bufio"
	"crypto/hmac"
	"crypto/sha256"
	"crypto/subtle"
	"encoding/hex"
	"encoding/json"
	"io"
	"net"
	"os"
	"path/filepath"
	"strings"
	"sync"
	"time"

	"ncidock/internal/agents"
	"ncidock/internal/dockcrypto"
)

const maxDepth = 8

// maxLine es el tamaño máximo de un evento de hook.
const maxLine = 256 * 1024

// AllowedKeys son los únicos campos que se reenvían. Se excluyen a propósito: prompt, transcript_path,
// last_assistant_message y tool_response (conversación y salidas completas).
var AllowedKeys = map[string]bool{
	"session_id": true, "cwd": true, "hook_event_name": true, "tool_name": true, "tool_input": true, "tool_use_id": true,
	"notification_type": true, "message": true, "source": true, "reason": true, "permission_mode": true, "turn_id": true, "model": true, "effort": true,
}

func Filter(payload map[string]any) map[string]any {
	out := map[string]any{}
	for k, v := range payload {
		if AllowedKeys[k] {
			out[k] = clip(v, 0)
		}
	}
	return out
}

// IsClipped: true si el recorte alteraría la entrada; entonces la acción no se puede decidir desde el dock.
func IsClipped(v any, depth int) bool {
	if depth > maxDepth {
		return true
	}
	switch x := v.(type) {
	case string:
		return len([]rune(x)) > 4000
	case map[string]any:
		if len(x) > 40 {
			return true
		}
		for _, e := range x {
			if IsClipped(e, depth+1) {
				return true
			}
		}
	case []any:
		if len(x) > 40 {
			return true
		}
		for _, e := range x {
			if IsClipped(e, depth+1) {
				return true
			}
		}
	}
	return false
}

func clip(v any, depth int) any {
	if depth > maxDepth {
		return "…"
	}
	switch x := v.(type) {
	case string:
		if r := []rune(x); len(r) > 4000 {
			return string(r[:4000]) + "…"
		}
		return x
	case map[string]any:
		o := map[string]any{}
		n := 0
		for k, e := range x {
			if n++; n > 40 {
				break
			}
			o[k] = clip(e, depth+1)
		}
		return o
	case []any:
		if len(x) > 40 {
			x = x[:40]
		}
		o := make([]any, len(x))
		for i, e := range x {
			o[i] = clip(e, depth+1)
		}
		return o
	}
	return v
}

type Info struct {
	Port  int    `json:"port"`
	Token string `json:"token"`
}

func infoPath(dir string) string { return filepath.Join(dir, "hook.json") }

type Server struct {
	Hub   *agents.Hub
	Token string
	ln    net.Listener
	dir   string
}

// clientAuth demuestra al servidor que el hook conoce el código SIN enviarlo: si otro proceso ocupara el puerto,
// no recibiría el código (ni podría falsificar la respuesta).
func clientAuth(token, nonce string) string {
	m := hmac.New(sha256.New, []byte(token))
	m.Write([]byte("ncidock-hook-request\x00" + nonce))
	return hex.EncodeToString(m.Sum(nil))
}

// proof demuestra que quien responde conoce el código de hook.json. Sin esto, otro proceso que ocupara el puerto
// (si la app se cerró y dejó el archivo) podría contestar «allow» y el agente ejecutaría la acción sin que nadie la apruebe.
func proof(token, nonce, decision, mode string, answers []string) string {
	m := hmac.New(sha256.New, []byte(token))
	m.Write([]byte("ncidock-hook-reply\x00" + nonce + "\x00" + decision + "\x00" + mode + "\x00" + strings.Join(answers, "\x1f")))
	return hex.EncodeToString(m.Sum(nil))
}

// Start abre el puerto local y deja Port y Token en dir/hook.json (solo lo lee este usuario).
func Start(hub *agents.Hub, dir string) (*Server, error) {
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		return nil, err
	}
	s := &Server{Hub: hub, Token: hex.EncodeToString(dockcrypto.RandomBytes(24)), ln: ln, dir: dir}
	if err := os.MkdirAll(dir, 0o700); err != nil {
		return nil, err
	}
	b, _ := json.Marshal(Info{Port: ln.Addr().(*net.TCPAddr).Port, Token: s.Token})
	if err := os.WriteFile(infoPath(dir), b, 0o600); err != nil {
		return nil, err
	}
	go s.serve()
	return s, nil
}

// Close cierra el puerto y borra hook.json: un archivo obsoleto apuntaría a un puerto que podría ocupar otro proceso.
func (s *Server) Close() {
	s.ln.Close()
	if s.dir != "" {
		if raw, err := os.ReadFile(infoPath(s.dir)); err == nil {
			var in Info
			if json.Unmarshal(raw, &in) == nil && in.Token == s.Token { // no se borra el archivo de otra instancia
				os.Remove(infoPath(s.dir))
			}
		}
	}
}

func (s *Server) serve() {
	for {
		c, err := s.ln.Accept()
		if err != nil {
			return
		}
		go s.handle(c)
	}
}

type connWaiter struct {
	c     net.Conn
	once  sync.Once
	token string
	nonce string
}

func (w *connWaiter) Reply(decision, mode string, answers []string) {
	w.once.Do(func() {
		m := map[string]any{"decision": decision}
		if mode != "" {
			m["mode"] = mode
		}
		if answers != nil {
			m["answers"] = answers
		}
		m["proof"] = proof(w.token, w.nonce, decision, mode, answers)
		b, _ := json.Marshal(m)
		w.c.SetWriteDeadline(time.Now().Add(2 * time.Second))
		_, _ = w.c.Write(append(b, '\n'))
		w.c.Close()
	})
}

func (s *Server) handle(c net.Conn) {
	c.SetReadDeadline(time.Now().Add(3 * time.Second))
	// Tope de lectura antes de autenticar: otro proceso del equipo no puede hacernos acumular memoria sin límite.
	r := bufio.NewReaderSize(io.LimitReader(c, maxLine+1), 64*1024)
	line, err := r.ReadBytes('\n')
	if err != nil || len(line) > maxLine {
		c.Close()
		return
	}
	var env struct {
		Auth          string         `json:"auth"`
		Nonce         string         `json:"nonce"`
		Agent         string         `json:"agent"`
		WantsDecision bool           `json:"wantsDecision"`
		Payload       map[string]any `json:"payload"`
		Truncated     bool           `json:"truncated"`
	}
	if json.Unmarshal(line, &env) != nil || env.Nonce == "" || subtle.ConstantTimeCompare([]byte(env.Auth), []byte(clientAuth(s.Token, env.Nonce))) != 1 ||
		(env.Agent != "claude" && env.Agent != "codex") {
		c.Close()
		return
	}
	e := agents.Envelope{Agent: env.Agent, WantsDecision: env.WantsDecision, Payload: Filter(env.Payload), Truncated: env.Truncated}
	if !env.WantsDecision {
		s.Hub.HandleHook(e, nil)
		c.Close()
		return
	}
	w := &connWaiter{c: c, token: s.Token, nonce: env.Nonce}
	c.SetReadDeadline(time.Time{})
	go func() { // si el hook se cierra (el agente resolvió por su cuenta), se deja de esperar
		_, err := r.ReadByte()
		if err != nil {
			s.Hub.WaiterClosed(w)
		}
	}()
	s.Hub.HandleHook(e, w)
}

// ---- cliente (ncidock-hook) ----

// Client envía el evento y, si espera una decisión, aguarda la respuesta. ok=false si la app no está abierta.
func Client(dir, agent string, payload map[string]any, truncated, wantsDecision bool, wait time.Duration) (reply map[string]any, ok bool) {
	raw, err := os.ReadFile(infoPath(dir))
	if err != nil {
		return nil, false
	}
	var in Info
	if json.Unmarshal(raw, &in) != nil || in.Port == 0 {
		return nil, false
	}
	c, err := net.DialTimeout("tcp", net.JoinHostPort("127.0.0.1", itoa(in.Port)), 300*time.Millisecond)
	if err != nil {
		return nil, false
	}
	defer c.Close()
	nonce := hex.EncodeToString(dockcrypto.RandomBytes(16))
	line, _ := json.Marshal(map[string]any{"auth": clientAuth(in.Token, nonce), "nonce": nonce, "agent": agent, "wantsDecision": wantsDecision, "payload": Filter(payload), "truncated": truncated})
	c.SetWriteDeadline(time.Now().Add(time.Second))
	if _, err := c.Write(append(line, '\n')); err != nil {
		return nil, false
	}
	if !wantsDecision {
		return nil, true
	}
	c.SetReadDeadline(time.Now().Add(wait))
	resp, err := bufio.NewReader(c).ReadBytes('\n')
	if err != nil && err != io.EOF {
		return nil, true
	}
	var m map[string]any
	if json.Unmarshal(resp, &m) != nil {
		return nil, true
	}
	// Solo se acepta una decisión de quien demuestra conocer el código de este usuario.
	decision, _ := m["decision"].(string)
	mode, _ := m["mode"].(string)
	var answers []string
	if a, ok := m["answers"].([]any); ok {
		for _, v := range a {
			s, _ := v.(string)
			answers = append(answers, s)
		}
	}
	got, _ := m["proof"].(string)
	if subtle.ConstantTimeCompare([]byte(got), []byte(proof(in.Token, nonce, decision, mode, answers))) != 1 {
		return nil, true
	}
	return m, true
}

func itoa(n int) string { b, _ := json.Marshal(n); return string(b) }
