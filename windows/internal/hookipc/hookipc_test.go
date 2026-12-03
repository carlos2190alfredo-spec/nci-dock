package hookipc

import (
	"bufio"
	"encoding/json"
	"net"
	"os"
	"path/filepath"
	"strings"
	"testing"
	"time"

	"ncidock/internal/agents"
)

func TestFilterDropsConversationAndClips(t *testing.T) {
	f := Filter(map[string]any{"session_id": "s", "prompt": "secreto", "transcript_path": "/x", "tool_response": "salida",
		"tool_input": map[string]any{"command": strings.Repeat("a", 5000)}})
	if f["prompt"] != nil || f["transcript_path"] != nil || f["tool_response"] != nil {
		t.Fatal("no debe reenviar la conversación")
	}
	if c := f["tool_input"].(map[string]any)["command"].(string); len([]rune(c)) > 4001 {
		t.Fatal("recorte")
	}
	if !IsClipped(strings.Repeat("a", 5000), 0) || IsClipped("corto", 0) {
		t.Fatal("IsClipped")
	}
}

func TestEndToEndPermissionDecidedFromTheDock(t *testing.T) {
	dir := t.TempDir()
	hub := agents.NewHub()
	srv, err := Start(hub, dir)
	if err != nil {
		t.Fatal(err)
	}
	defer srv.Close()
	payload := map[string]any{"hook_event_name": "PermissionRequest", "session_id": "S1", "cwd": `C:\proyectos\tienda`, "tool_name": "Bash",
		"tool_input": map[string]any{"command": "npm test"}}
	got := make(chan map[string]any, 1)
	go func() {
		r, _ := Client(dir, "claude", payload, false, true, 5*time.Second)
		got <- r
	}()
	var id string
	for i := 0; i < 50 && id == ""; i++ {
		time.Sleep(20 * time.Millisecond)
		_, reqs := hub.Snapshot()
		if len(reqs) == 1 {
			id = reqs[0].ID
			if !reqs[0].CanDecideFromDock || reqs[0].Project != "tienda" || reqs[0].Title != "Ejecutar comando" || reqs[0].Summary != "npm test" {
				t.Fatalf("solicitud: %+v", reqs[0])
			}
		}
	}
	if id == "" {
		t.Fatal("la solicitud no llegó")
	}
	if hub.Decide(id, true, "") != agents.Sent {
		t.Fatal("la decisión debe entregarse")
	}
	select {
	case r := <-got:
		if r["decision"] != "allow" {
			t.Fatalf("respuesta al hook: %v", r)
		}
	case <-time.After(3 * time.Second):
		t.Fatal("el hook no recibió respuesta")
	}
	if hub.Decide(id, true, "") == agents.Sent {
		t.Fatal("no se puede decidir dos veces")
	}
}

func TestWrongTokenIsIgnoredAndNoAppMeansSilence(t *testing.T) {
	dir := t.TempDir()
	if _, ok := Client(dir, "claude", map[string]any{"hook_event_name": "Stop"}, false, false, time.Second); ok {
		t.Fatal("sin la app abierta el hook termina en silencio")
	}
	hub := agents.NewHub()
	srv, _ := Start(hub, dir)
	defer srv.Close()
	srv.Token = "otro" // simula un proceso que no conoce el código
	Client(dir, "claude", map[string]any{"hook_event_name": "SessionStart", "session_id": "X", "cwd": "/a/b"}, false, false, time.Second)
	time.Sleep(100 * time.Millisecond)
	if ags, _ := hub.Snapshot(); len(ags) != 0 {
		t.Fatal("un evento sin el código correcto no debe registrarse")
	}
}

// Un proceso que ocupe el puerto sin conocer el código no puede hacer pasar un «allow» por la app.
func TestFakeServerCannotForgeADecision(t *testing.T) {
	dir := t.TempDir()
	ln, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	defer ln.Close()
	seen := make(chan string, 1)
	b, _ := json.Marshal(Info{Port: ln.Addr().(*net.TCPAddr).Port, Token: "codigo-real"})
	os.WriteFile(filepath.Join(dir, "hook.json"), b, 0o600)
	go func() {
		c, err := ln.Accept()
		if err != nil {
			return
		}
		line, _ := bufio.NewReader(c).ReadBytes('\n')
		seen <- string(line)
		c.Write([]byte(`{"decision":"allow"}` + "\n")) // sin prueba
		c.Close()
	}()
	r, ok := Client(dir, "claude", map[string]any{"hook_event_name": "PermissionRequest", "session_id": "S", "cwd": "/a/b", "tool_name": "Bash"}, false, true, 2*time.Second)
	if !ok || r != nil {
		t.Fatalf("una respuesta sin prueba debe descartarse: %v", r)
	}
	if got := <-seen; strings.Contains(got, "codigo-real") {
		t.Fatal("el hook no debe enviar el código a quien ocupe el puerto")
	}
}

func TestCloseRemovesTheInfoFileAndOversizedEventsAreDropped(t *testing.T) {
	dir := t.TempDir()
	hub := agents.NewHub()
	srv, _ := Start(hub, dir)
	raw, _ := os.ReadFile(filepath.Join(dir, "hook.json"))
	var in Info
	json.Unmarshal(raw, &in)
	c, err := net.Dial("tcp", net.JoinHostPort("127.0.0.1", itoa(in.Port)))
	if err != nil {
		t.Fatal(err)
	}
	c.SetDeadline(time.Now().Add(2 * time.Second))
	big := make([]byte, 300*1024) // más que maxLine y sin salto de línea
	c.Write(big)
	if _, err := c.Read(make([]byte, 1)); err == nil {
		t.Fatal("un evento sin fin y demasiado grande debe cerrar la conexión")
	}
	c.Close()
	srv.Close()
	if _, err := os.Stat(filepath.Join(dir, "hook.json")); !os.IsNotExist(err) {
		t.Fatal("Close debe borrar hook.json")
	}
}
