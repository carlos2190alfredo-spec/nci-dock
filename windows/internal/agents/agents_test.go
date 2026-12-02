package agents

import (
	"strings"
	"testing"
	"time"
)

type fakeWaiter struct {
	decision string
	answers  []string
	done     chan struct{}
}

func newWaiter() *fakeWaiter { return &fakeWaiter{done: make(chan struct{}, 4)} }
func (f *fakeWaiter) Reply(d, m string, a []string) {
	if f.decision == "" {
		f.decision, f.answers = d, a
		f.done <- struct{}{}
	}
}

func ev(agent string, w Waiter, p map[string]any) (Envelope, Waiter) {
	return Envelope{Agent: agent, WantsDecision: w != nil, Payload: p}, w
}

func TestSessionLifecycle(t *testing.T) {
	h := NewHub()
	send := func(p map[string]any) { e, w := ev("claude", nil, p); h.HandleHook(e, w) }
	send(map[string]any{"hook_event_name": "SessionStart", "session_id": "S", "cwd": "/home/ana/web"})
	send(map[string]any{"hook_event_name": "UserPromptSubmit", "session_id": "S", "cwd": "/home/ana/web", "effort": map[string]any{"level": "high"}})
	send(map[string]any{"hook_event_name": "PreToolUse", "session_id": "S", "tool_name": "Edit"})
	ags, _ := h.Snapshot()
	if len(ags) != 1 || ags[0].State != "working" || ags[0].Project != "web" || *ags[0].Effort != "high" || *ags[0].Detail != "Usando Edit" || ags[0].TurnStarted == nil {
		t.Fatalf("trabajando: %+v", ags)
	}
	send(map[string]any{"hook_event_name": "Stop", "session_id": "S"})
	ags, _ = h.Snapshot()
	if ags[0].State != "finished" || ags[0].DoneAt == nil || ags[0].TurnStarted != nil {
		t.Fatalf("terminado: %+v", ags[0])
	}
	send(map[string]any{"hook_event_name": "SessionEnd", "session_id": "S"})
	if ags, _ = h.Snapshot(); ags[0].State != "disconnected" {
		t.Fatal("cerrada")
	}
}

func TestPermissionAllowDenyAndDoubleDecision(t *testing.T) {
	h := NewHub()
	w := newWaiter()
	e, ww := ev("claude", w, map[string]any{"hook_event_name": "PermissionRequest", "session_id": "S", "cwd": "/x/y", "tool_name": "Bash", "tool_input": map[string]any{"command": "rm -rf build", "description": "limpiar"}})
	h.HandleHook(e, ww)
	ags, reqs := h.Snapshot()
	if ags[0].State != "permission" || len(reqs) != 1 || !reqs[0].CanDecideFromDock {
		t.Fatalf("permiso: %+v %+v", ags, reqs)
	}
	// Siempre el comando literal, nunca la descripción del agente.
	if reqs[0].Summary != "rm -rf build" {
		t.Fatalf("resumen: %q", reqs[0].Summary)
	}
	if h.Decide(reqs[0].ID, false, "") != Sent || w.decision != "deny" {
		t.Fatal("rechazo")
	}
	if h.Decide(reqs[0].ID, true, "") != NotFound {
		t.Fatal("una solicitud ya resuelta no se decide otra vez")
	}
	if ags, _ = h.Snapshot(); ags[0].State != "working" {
		t.Fatal("tras decidir, la sesión sigue trabajando")
	}
}

func TestCodexIsNotHeldByDefaultAndHookCancelled(t *testing.T) {
	h := NewHub()
	w := newWaiter()
	e, ww := ev("codex", w, map[string]any{"hook_event_name": "PermissionRequest", "session_id": "C", "tool_name": "shell", "tool_input": map[string]any{"command": []any{"ls", "-la"}}})
	h.HandleHook(e, ww)
	if w.decision != "none" {
		t.Fatalf("Codex no se retiene por defecto: %q", w.decision)
	}
	if _, reqs := h.Snapshot(); len(reqs) != 1 || reqs[0].CanDecideFromDock || reqs[0].Summary != "ls -la" {
		t.Fatalf("solicitud de Codex: %+v", reqs)
	}
	h.Settings = func() Settings { return Settings{ClaudeDockDecisions: true, CodexHold: true} }
	w2 := newWaiter()
	e2, ww2 := ev("codex", w2, map[string]any{"hook_event_name": "PermissionRequest", "session_id": "C2", "tool_name": "shell", "tool_input": map[string]any{"command": "dir"}})
	h.HandleHook(e2, ww2)
	_, reqs := h.Snapshot()
	var held string
	for _, r := range reqs {
		if r.SessionID == "C2" && r.CanDecideFromDock {
			held = r.ID
		}
	}
	if held == "" {
		t.Fatal("con la opción activada Codex se retiene")
	}
	h.WaiterClosed(w2) // el hook se cerró: ya no se puede decidir
	if h.Decide(held, true, "") != NotDecidable {
		t.Fatal("tras cerrarse el hook no se puede decidir desde el dock")
	}
}

func TestQuestionAnswerAndIncompleteActionsAreDecidableWithWarning(t *testing.T) {
	h := NewHub()
	w := newWaiter()
	in := map[string]any{"questions": []any{map[string]any{"question": "¿Cuál?", "header": "H", "options": []any{map[string]any{"label": "Uno"}, map[string]any{"label": "Dos"}}}}}
	e, ww := ev("claude", w, map[string]any{"hook_event_name": "PermissionRequest", "session_id": "Q", "tool_name": "AskUserQuestion", "tool_input": in})
	h.HandleHook(e, ww)
	_, reqs := h.Snapshot()
	if len(reqs) != 1 || reqs[0].Kind != "question" || len(reqs[0].Questions) != 1 || !reqs[0].CanDecideFromDock {
		t.Fatalf("pregunta: %+v", reqs)
	}
	if h.Answer(reqs[0].ID, []string{}) != NotDecidable {
		t.Fatal("respuestas incompletas")
	}
	if h.Answer(reqs[0].ID, []string{"Dos"}) != Sent || w.decision != "answer" || w.answers[0] != "Dos" {
		t.Fatal("respuesta")
	}
	w2 := newWaiter()
	e2 := Envelope{Agent: "claude", WantsDecision: true, Truncated: true, Payload: map[string]any{"hook_event_name": "PermissionRequest", "session_id": "T", "tool_name": "Bash", "tool_input": map[string]any{"command": "x"}}}
	h.HandleHook(e2, w2)
	if w2.decision != "" {
		t.Fatal("una acción recortada se retiene para que la persona decida (con aviso), no se responde sola")
	}
	if _, rs := h.Snapshot(); !func() bool {
		for _, r := range rs {
			if r.SessionID == "T" && r.CanDecideFromDock && r.Partial {
				return true
			}
		}
		return false
	}() {
		t.Fatal("la acción recortada debe poder decidirse y marcarse como parcial")
	}
}

func TestStopResolvesPendingAndDismissReturnsOnNewActivity(t *testing.T) {
	h := NewHub()
	w := newWaiter()
	e, ww := ev("claude", w, map[string]any{"hook_event_name": "PermissionRequest", "session_id": "D", "cwd": "/p", "tool_name": "Bash", "tool_input": map[string]any{"command": "ls"}})
	h.HandleHook(e, ww)
	if msg := h.Dismiss("claude:D"); msg == "" {
		t.Fatal("una sesión que espera un permiso no se puede quitar")
	}
	e2, w2 := ev("claude", nil, map[string]any{"hook_event_name": "Stop", "session_id": "D"})
	h.HandleHook(e2, w2)
	select {
	case <-w.done:
	case <-time.After(time.Second):
		t.Fatal("al terminar el turno se libera el hook")
	}
	if msg := h.Dismiss("claude:D"); msg != "" {
		t.Fatalf("ya se puede quitar: %s", msg)
	}
	if ags, _ := h.Snapshot(); len(ags) != 0 {
		t.Fatal("quitada del panel")
	}
	e3, w3 := ev("claude", nil, map[string]any{"hook_event_name": "SessionEnd", "session_id": "D"})
	h.HandleHook(e3, w3)
	if ags, _ := h.Snapshot(); len(ags) != 0 {
		t.Fatal("el cierre automático no devuelve la sesión al panel")
	}
	e4, w4 := ev("claude", nil, map[string]any{"hook_event_name": "UserPromptSubmit", "session_id": "D"})
	h.HandleHook(e4, w4)
	if ags, _ := h.Snapshot(); len(ags) != 1 {
		t.Fatal("actividad nueva la devuelve")
	}
}

func TestLongActionStillShowsDecisionButtonsWithWarning(t *testing.T) {
	h := NewHub()
	h.Settings = func() Settings { return Settings{ClaudeDockDecisions: true} }
	w := newWaiter()
	e, ww := ev("claude", w, map[string]any{"hook_event_name": "PermissionRequest", "session_id": "L", "tool_name": "Write", "tool_input": map[string]any{"content": strings.Repeat("x", 5000)}})
	h.HandleHook(e, ww)
	_, reqs := h.Snapshot()
	if len(reqs) != 1 || !reqs[0].CanDecideFromDock || !reqs[0].Partial {
		t.Fatalf("una acción larga debe poder decidirse y marcarse como parcial: %+v", reqs)
	}
	if w.decision != "" {
		t.Fatalf("el hook debe seguir esperando la decisión de la persona, no responder solo: %q", w.decision)
	}
}

func TestLateNoticeDoesNotReleaseWaitingHook(t *testing.T) {
	h := NewHub()
	h.Settings = func() Settings { return Settings{ClaudeDockDecisions: true} }
	w := newWaiter()
	in := map[string]any{"command": "ls"}
	e, ww := ev("claude", w, map[string]any{"hook_event_name": "PermissionRequest", "session_id": "R", "tool_name": "Bash", "tool_input": in})
	h.HandleHook(e, ww)
	// Llega después el PreToolUse de la misma acción (sin hook que espere).
	w2 := newWaiter()
	e2 := Envelope{Agent: "claude", WantsDecision: false, Payload: map[string]any{"hook_event_name": "PreToolUse", "session_id": "R", "tool_name": "Bash", "tool_input": in}}
	h.HandleHook(e2, w2)
	if w.decision != "" {
		t.Fatalf("el hook que espera no debe soltarse: %q", w.decision)
	}
	if _, reqs := h.Snapshot(); len(reqs) != 1 || !reqs[0].CanDecideFromDock {
		t.Fatalf("la solicitud debe seguir decidible: %+v", reqs)
	}
}
