// Package agents sigue las sesiones de Claude Code y Codex a partir de los eventos de sus hooks oficiales y
// gestiona las solicitudes de permiso y las preguntas. Replica mac/Sources/NCIDockHelper/AgentHub.swift.
//
// Garantía: el hook nunca decide por su cuenta. Solo se devuelve «allow», «deny» o «answer» si la persona lo
// eligió en el dock; en cualquier otro caso se devuelve «none» y el agente muestra su propio diálogo.
package agents

import (
	"crypto/sha256"
	"encoding/hex"
	"encoding/json"
	"fmt"
	"sort"
	"strings"
	"sync"
	"time"

	"ncidock/internal/wire"
)

// Waiter es el hook que espera una decisión (conexión abierta con ncidock-hook).
type Waiter interface {
	Reply(decision string, mode string, answers []string)
}

type Settings struct {
	ClaudeDockDecisions bool // responder a Claude desde el dock
	CodexHold           bool // retener los avisos de Codex para decidirlos en el dock
}

type Envelope struct {
	Agent         string
	WantsDecision bool
	Payload       map[string]any
	Truncated     bool
}

type Result int

const (
	Sent Result = iota
	NotDecidable
	NotFound
)

type Hub struct {
	mu        sync.Mutex
	agents    map[string]*wire.AgentSession
	requests  map[string]*wire.PendingRequest
	waiting   map[string]*waiting
	dismissed map[string]bool

	Now      func() float64
	Say      func(text string, args ...any) string // texto en el idioma del teléfono
	Settings func() Settings
	OnChange func()
	Log      func(format string, args ...any)
}

type waiting struct {
	w     Waiter
	timer *time.Timer
}

func NewHub() *Hub {
	return &Hub{
		agents: map[string]*wire.AgentSession{}, requests: map[string]*wire.PendingRequest{}, waiting: map[string]*waiting{}, dismissed: map[string]bool{},
		Now:      func() float64 { return float64(time.Now().UnixNano()) / 1e9 },
		Say:      func(t string, a ...any) string { return format(t, a) },
		Settings: func() Settings { return Settings{ClaudeDockDecisions: true} },
	}
}

func format(t string, args []any) string {
	for i, a := range args {
		t = strings.ReplaceAll(t, fmt.Sprintf("{%d}", i), fmt.Sprint(a))
	}
	return t
}

func (h *Hub) logf(f string, a ...any) {
	if h.Log != nil {
		h.Log(f, a...)
	}
}

func (h *Hub) changed() {
	if h.OnChange != nil {
		go h.OnChange()
	}
}

func (h *Hub) say(t string, a ...any) string { return h.Say(t, a...) }

// ---- eventos de los hooks ----

func str(m map[string]any, k string) string { s, _ := m[k].(string); return s }

func ProjectName(cwd string) string {
	cwd = strings.TrimRight(strings.ReplaceAll(cwd, "\\", "/"), "/")
	if i := strings.LastIndex(cwd, "/"); i >= 0 {
		cwd = cwd[i+1:]
	}
	if cwd == "" {
		return "Sin proyecto" // identificador: el teléfono lo traduce al mostrarlo
	}
	return cwd
}

// keepsDismissed: eventos que llegan solos tras terminar y no devuelven la sesión al panel.
func keepsDismissed(event, notificationType string) bool {
	return event == "SessionEnd" || (event == "Notification" && (notificationType == "idle_prompt" || notificationType == "agent_needs_input"))
}

func trunc(s string, n int) string { return wire.Truncated(s, n) }

// HandleHook procesa un evento. w es nil salvo que el hook espere una decisión (PermissionRequest).
func (h *Hub) HandleHook(env Envelope, w Waiter) {
	p := env.Payload
	event, sessionID, cwd := str(p, "hook_event_name"), str(p, "session_id"), str(p, "cwd")
	if sessionID == "" {
		sessionID = "?"
	}
	key := env.Agent + ":" + sessionID
	t := h.Now()
	toolName := str(p, "tool_name")
	toolInput := p["tool_input"]
	h.logf("hook %s %s session=%.8s", env.Agent, event, sessionID)

	h.mu.Lock()
	defer h.mu.Unlock()
	if h.dismissed[key] && keepsDismissed(event, str(p, "notification_type")) {
		if w != nil {
			w.Reply("none", "", nil)
		}
		return
	}
	s := h.agents[key]
	existed := s != nil
	if s == nil {
		s = &wire.AgentSession{Key: key, Agent: env.Agent, SessionID: sessionID, Project: ProjectName(cwd), Cwd: cwd, State: "unknown", LastActivity: t, LastEvent: event, Source: "hook"}
	}
	if cwd != "" && s.Cwd != cwd {
		s.Cwd, s.Project = cwd, ProjectName(cwd)
	}
	prevState, prevActivity := s.State, s.LastActivity
	s.LastActivity, s.LastEvent = t, event
	if eff, ok := p["effort"].(map[string]any); ok {
		if l := str(eff, "level"); l != "" {
			s.Effort = wire.Str(trunc(l, 12))
		}
	}
	if m := str(p, "permission_mode"); m != "" {
		s.Mode = wire.Str(trunc(m, 20))
	}
	if m := str(p, "model"); m != "" {
		s.Model = wire.Str(trunc(m, 40))
	}
	isAsk := toolName == "AskUserQuestion" || toolName == "request_user_input"
	hash := hashOf(toolName, toolInput)

	switch event {
	case "SessionStart":
		s.State, s.Detail = "finished", wire.Str(h.say("Sesión iniciada"))
	case "UserPromptSubmit":
		s.State, s.Detail = "working", wire.Str(h.say("Procesando tu mensaje"))
		ongoing := existed && (prevState == "working" || prevState == "permission" || prevState == "waitingInput") && t-prevActivity < 600
		if s.TurnStarted == nil || !ongoing {
			s.TurnStarted = wire.Flt(t)
		}
		s.DoneAt, s.TurnSec = nil, nil
		h.resolveSession(key, map[string]bool{"question": true, "idle": true}, "resolvedElsewhere")
		for _, r := range h.pending(key) {
			if r.Kind == "permission" && h.waiting[r.ID] == nil {
				h.setStatus(r.ID, "resolvedElsewhere")
			}
		}
	case "PreToolUse":
		s.State = "working"
		if toolName != "" {
			s.Detail = wire.Str(h.say("Usando {0}", toolName))
		}
		if isAsk {
			s.State = "waitingInput"
			q := questionText(toolInput)
			if q == "" {
				q = h.say("El agente te hizo una pregunta")
			}
			h.agents[key] = s
			h.addRequest(env.Agent, s, "question", h.say("Pregunta"), toolName, q, q, nil, hash, parseQuestions(toolInput), false)
		}
	case "PostToolUse", "PostToolUseFailure":
		s.State = "working"
		if toolName != "" {
			s.Detail = wire.Str(h.say("Usó {0}", toolName))
		}
		h.resolveMatching(key, toolName, hash)
		for _, r := range h.pending(key) {
			if r.Kind == "permission" && h.waiting[r.ID] != nil {
				s.State = "permission"
			}
		}
		if isAsk {
			h.resolveSession(key, map[string]bool{"question": true}, "resolvedElsewhere")
		}
	case "PermissionRequest":
		h.agents[key] = s
		if isAsk {
			s.State = "waitingInput"
			q := questionText(toolInput)
			if q == "" {
				q = h.say("El agente te hizo una pregunta")
			}
			var specs []wire.QuestionSpec
			if !env.Truncated {
				specs = parseQuestions(toolInput)
			}
			h.addRequest(env.Agent, s, "question", h.say("Pregunta"), toolName, q, q, w, hash, specs, false)
			return
		}
		s.State = "permission"
		title, summary, full := h.describe(toolName, toolInput)
		incomplete := env.Truncated || len([]rune(full)) > 4000
		if incomplete {
			full = h.say("⚠ La acción es demasiado larga para mostrarse completa. Revísala y decídela en la app.\n\n") + full
		}
		h.addRequest(env.Agent, s, "permission", title, toolName, summary, full, w, hash, nil, incomplete)
		return
	case "PermissionDenied":
		id := key + "#" + hash
		if r := h.requests[id]; r != nil && r.Status == "pending" {
			if wt := h.waiting[id]; wt != nil {
				delete(h.waiting, id)
				wt.stop()
				wt.w.Reply("none", "", nil)
			}
			h.setStatus(id, "resolvedElsewhere")
		}
		s.State = "working"
	case "Notification":
		typ, msg := str(p, "notification_type"), trunc(str(p, "message"), 200)
		switch {
		case typ == "permission_prompt" && (strings.Contains(msg, "AskUserQuestion") || strings.Contains(msg, "request_user_input")):
			s.State = "waitingInput"
			if !h.hasPending(key, "question") {
				h.agents[key] = s
				h.addRequest(env.Agent, s, "question", h.say("Pregunta"), "AskUserQuestion", h.say("El agente te hizo una pregunta"), msg, nil, "", nil, false)
			}
		case typ == "permission_prompt":
			s.State = "permission"
			if !h.hasPending(key, "permission") {
				sum := msg
				if sum == "" {
					sum = h.say("El agente necesita tu permiso")
				}
				h.agents[key] = s
				h.addRequest(env.Agent, s, "permission", h.say("Permiso solicitado"), "", sum, msg, nil, "", nil, false)
			}
		case typ == "idle_prompt" || typ == "agent_needs_input":
			s.State, s.Detail = "waitingInput", wire.Str(h.say("Esperando tu respuesta"))
			if len(h.pending(key)) == 0 {
				sum := msg
				if sum == "" {
					sum = h.say("El agente espera tu siguiente mensaje")
				}
				h.agents[key] = s
				h.addRequest(env.Agent, s, "idle", h.say("Esperando tu respuesta"), "", sum, msg, nil, "", nil, false)
			}
		case strings.HasPrefix(typ, "elicitation"):
			s.State = "waitingInput"
			sum := msg
			if sum == "" {
				sum = h.say("El agente necesita un dato")
			}
			h.agents[key] = s
			h.addRequest(env.Agent, s, "question", h.say("Pregunta"), "", sum, msg, nil, "", nil, false)
		}
	case "Stop", "Interrupt", "StopFailure":
		s.State = "finished"
		if event == "Stop" {
			s.Detail = wire.Str(h.say("Turno terminado"))
			if s.TurnStarted != nil {
				s.DoneAt, s.TurnSec = wire.Flt(t), wire.Flt(float64(int64(t-*s.TurnStarted+0.5)))
			}
		} else {
			s.Detail = wire.Str(h.say("Turno interrumpido"))
		}
		s.TurnStarted = nil
		h.resolveSession(key, map[string]bool{"permission": true, "question": true, "idle": true}, "resolvedElsewhere")
	case "SessionEnd":
		s.State, s.Detail = "disconnected", wire.Str(h.say("Sesión cerrada"))
		h.resolveSession(key, map[string]bool{"permission": true, "question": true, "idle": true}, "resolvedElsewhere")
	}
	h.upsert(s)
	if w != nil {
		w.Reply("none", "", nil)
	}
}

func (h *Hub) upsert(s *wire.AgentSession) {
	delete(h.dismissed, s.Key)
	h.agents[s.Key] = s
	h.changed()
}

// ---- solicitudes ----

func (h *Hub) pending(key string) []*wire.PendingRequest {
	var out []*wire.PendingRequest
	for _, r := range h.requests {
		if r.SessionKey == key && r.Status == "pending" {
			out = append(out, r)
		}
	}
	sort.Slice(out, func(i, j int) bool { return out[i].CreatedAt < out[j].CreatedAt })
	return out
}

func (h *Hub) hasPending(key, kind string) bool {
	for _, r := range h.pending(key) {
		if r.Kind == kind {
			return true
		}
	}
	return false
}

func (h *Hub) setStatus(id, st string) {
	r := h.requests[id]
	if r == nil {
		return
	}
	r.Status, r.CanDecideFromDock = st, false
	h.changed()
	// Las solicitudes cerradas se muestran unos segundos como confirmación y luego desaparecen.
	time.AfterFunc(8*time.Second, func() {
		h.mu.Lock()
		if cur := h.requests[id]; cur != nil && cur.Status != "pending" {
			delete(h.requests, id)
		}
		h.mu.Unlock()
		h.changed()
	})
}

func (h *Hub) resolveSession(key string, kinds map[string]bool, status string) {
	for _, r := range h.pending(key) {
		if kinds[r.Kind] {
			if wt := h.waiting[r.ID]; wt != nil {
				delete(h.waiting, r.ID)
				wt.stop()
				wt.w.Reply("none", "", nil)
			}
			h.setStatus(r.ID, status)
		}
	}
}

// resolveMatching cierra solo la solicitud de esa ejecución (ver mac/.../RequestMatching.swift).
func (h *Hub) resolveMatching(key, tool, hash string) {
	exact := key + "#" + hash
	if r := h.requests[exact]; r != nil && r.Status == "pending" {
		h.closeWaiting(exact)
		h.setStatus(exact, "resolvedElsewhere")
		return
	}
	mutable := map[string]bool{"ExitPlanMode": true, "AskUserQuestion": true, "request_user_input": true}
	if !mutable[tool] {
		return
	}
	for _, r := range h.pending(key) {
		if r.Kind == "permission" && r.ToolName != nil && *r.ToolName == tool {
			h.closeWaiting(r.ID)
			h.setStatus(r.ID, "resolvedElsewhere")
			return
		}
	}
}

func (h *Hub) closeWaiting(id string) {
	if wt := h.waiting[id]; wt != nil {
		delete(h.waiting, id)
		wt.stop()
		wt.w.Reply("none", "", nil)
	}
}

func (wt *waiting) stop() {
	if wt.timer != nil {
		wt.timer.Stop()
	}
}

func (h *Hub) addRequest(agent string, s *wire.AgentSession, kind, title, tool, summary, full string, w Waiter, hash string, questions []wire.QuestionSpec, incomplete bool) {
	id := s.Key + "#" + kind
	if hash != "" {
		id = s.Key + "#" + hash
	}
	// Un aviso sin hook (w nil) nunca suelta el hook que ya espera la decisión de esa misma solicitud.
	if ex := h.requests[id]; ex != nil && ex.Status == "pending" && w == nil {
		return
	}
	if old := h.waiting[id]; old != nil {
		delete(h.waiting, id)
		old.stop()
		old.w.Reply("none", "", nil)
	}
	decidable := false
	hold := 0.0
	var answerable bool
	if kind == "permission" {
		answerable = true
	} else {
		answerable = kind == "question" && agent == "claude" && questions != nil
	}
	if w != nil && answerable {
		set := h.Settings()
		if agent == "claude" {
			decidable, hold = set.ClaudeDockDecisions, 585
		} else if agent == "codex" {
			decidable, hold = set.CodexHold, 585
		}
		if decidable {
			wt := &waiting{w: w}
			wt.timer = time.AfterFunc(time.Duration(hold)*time.Second, func() {
				h.mu.Lock()
				cur := h.waiting[id]
				if cur == wt {
					delete(h.waiting, id)
					if r := h.requests[id]; r != nil {
						r.CanDecideFromDock = false // sigue visible: ahora se resuelve en la app oficial
					}
				}
				h.mu.Unlock()
				if cur == wt {
					wt.w.Reply("none", "", nil)
					h.changed()
				}
			})
			h.waiting[id] = wt
		} else {
			w.Reply("none", "", nil)
		}
	} else if w != nil {
		w.Reply("none", "", nil)
	}
	label := "Abrir Claude"
	if agent == "codex" {
		label = "Abrir Codex"
	}
	r := &wire.PendingRequest{ID: id, Agent: agent, SessionKey: s.Key, SessionID: s.SessionID, Project: s.Project, Cwd: s.Cwd, Kind: kind, Title: title,
		Summary: trunc(summary, 160), FullAction: trunc(full, 4000), CreatedAt: h.Now(), Status: "pending", CanDecideFromDock: decidable,
		OpenTarget: wire.OpenTarget{Precision: "app", Label: label}, Questions: questions, Partial: incomplete}
	if tool != "" {
		r.ToolName = wire.Str(tool)
	}
	h.requests[id] = r
	h.logf("request %s agent=%s decidable=%v", kind, agent, decidable)
	h.changed()
}

// WaiterClosed avisa de que el hook se cerró (el agente resolvió por su cuenta o lo terminó).
func (h *Hub) WaiterClosed(w Waiter) {
	h.mu.Lock()
	for id, wt := range h.waiting {
		if wt.w == w {
			delete(h.waiting, id)
			wt.stop()
			if r := h.requests[id]; r != nil {
				r.CanDecideFromDock = false
			}
		}
	}
	h.mu.Unlock()
	h.changed()
}

// ---- decisiones desde el dock ----

func (h *Hub) Decide(id string, allow bool, mode string) Result {
	h.mu.Lock()
	defer h.mu.Unlock()
	r := h.requests[id]
	if r == nil || r.Status != "pending" {
		return NotFound
	}
	wt := h.waiting[id]
	if r.Kind != "permission" || !r.CanDecideFromDock || wt == nil {
		return NotDecidable
	}
	delete(h.waiting, id)
	wt.stop()
	// Windows (beta): el cambio de modo de permisos al aprobar no está disponible.
	d := "deny"
	if allow {
		d = "allow"
	}
	wt.w.Reply(d, "", nil)
	if allow {
		h.setStatus(id, "allowed")
	} else {
		h.setStatus(id, "denied")
	}
	if s := h.agents[r.SessionKey]; s != nil {
		s.State, s.LastActivity = "working", h.Now()
		if allow {
			s.Detail = wire.Str(h.say("Aprobado desde el dock"))
		} else {
			s.Detail = wire.Str(h.say("Rechazado desde el dock"))
		}
	}
	h.logf("decision from dock agent=%s allow=%v", r.Agent, allow)
	return Sent
}

func validAnswers(a []string, n int) bool {
	if len(a) != n {
		return false
	}
	for _, x := range a {
		if strings.TrimSpace(x) == "" || len([]rune(x)) > 1000 {
			return false
		}
	}
	return true
}

func (h *Hub) Answer(id string, answers []string) Result {
	h.mu.Lock()
	defer h.mu.Unlock()
	r := h.requests[id]
	if r == nil || r.Status != "pending" {
		return NotFound
	}
	wt := h.waiting[id]
	if r.Kind != "question" || !r.CanDecideFromDock || r.Questions == nil || !validAnswers(answers, len(r.Questions)) || wt == nil {
		return NotDecidable
	}
	delete(h.waiting, id)
	wt.stop()
	wt.w.Reply("answer", "", answers)
	h.setStatus(id, "allowed")
	if s := h.agents[r.SessionKey]; s != nil {
		s.State, s.LastActivity, s.Detail = "working", h.Now(), wire.Str(h.say("Respondido desde el dock"))
	}
	return Sent
}

// ---- panel ----

// Dismiss quita una sesión que no trabaja ni espera una decisión, solo del panel del dock.
func (h *Hub) Dismiss(key string) string {
	h.mu.Lock()
	defer h.mu.Unlock()
	s := h.agents[key]
	if s == nil {
		return ""
	}
	busy := s.State == "working" || s.State == "permission"
	for _, r := range h.pending(key) {
		if r.Kind != "idle" {
			busy = true
		}
	}
	if busy {
		return h.say("Esa sesión está trabajando o espera una decisión")
	}
	for _, r := range h.pending(key) {
		delete(h.requests, r.ID)
	}
	delete(h.agents, key)
	h.dismissed[key] = true
	h.changed()
	return ""
}

func rank(s string) int {
	return map[string]int{"permission": 0, "waitingInput": 1, "working": 2, "finished": 3, "unknown": 4, "disconnected": 5}[s]
}

func (h *Hub) Snapshot() ([]wire.AgentSession, []wire.PendingRequest) {
	h.mu.Lock()
	defer h.mu.Unlock()
	ags := make([]wire.AgentSession, 0, len(h.agents))
	for _, a := range h.agents {
		ags = append(ags, *a)
	}
	sort.Slice(ags, func(i, j int) bool {
		if rank(ags[i].State) != rank(ags[j].State) {
			return rank(ags[i].State) < rank(ags[j].State)
		}
		return ags[i].LastActivity > ags[j].LastActivity
	})
	reqs := make([]wire.PendingRequest, 0, len(h.requests))
	for _, r := range h.requests {
		reqs = append(reqs, *r)
	}
	sort.Slice(reqs, func(i, j int) bool { return reqs[i].CreatedAt < reqs[j].CreatedAt })
	return ags, reqs
}

// Sweep: sin eventos durante un tiempo, el estado deja de presentarse como vigente.
func (h *Hub) Sweep() {
	h.mu.Lock()
	t := h.Now()
	dirty := false
	for k, s := range h.agents {
		age := t - s.LastActivity
		switch {
		case age > 12*3600:
			delete(h.agents, k)
			dirty = true
		case s.State == "working" && age > 15*60:
			s.State, s.Detail, s.TurnStarted = "unknown", wire.Str(h.say("Sin eventos recientes")), nil
			dirty = true
		case (s.State == "finished" || s.State == "waitingInput") && age > 3*3600:
			s.State = "unknown"
			dirty = true
		}
	}
	for id, r := range h.requests {
		if r.Status == "pending" && t-r.CreatedAt > 6*3600 {
			h.closeWaiting(id)
			r.Status = "expired"
			dirty = true
			id := id
			time.AfterFunc(8*time.Second, func() { h.mu.Lock(); delete(h.requests, id); h.mu.Unlock(); h.changed() })
		}
	}
	h.mu.Unlock()
	if dirty {
		h.changed()
	}
}

// Connected indica si hay alguna sesión conocida (para el estado de las integraciones).
func (h *Hub) Known(agent string) bool {
	h.mu.Lock()
	defer h.mu.Unlock()
	for _, a := range h.agents {
		if a.Agent == agent {
			return true
		}
	}
	return false
}

// ---- utilidades ----

func hashOf(tool string, input any) string {
	if m, ok := input.(map[string]any); ok {
		if _, has := m["command"]; has {
			c := map[string]any{}
			for k, v := range m {
				if k != "description" {
					c[k] = v
				}
			}
			input = c
		}
	}
	b := []byte(tool)
	if input != nil {
		if j, err := json.Marshal(input); err == nil {
			b = append(b, j...)
		}
	}
	sum := sha256.Sum256(b)
	return hex.EncodeToString(sum[:6])
}

func questionText(input any) string {
	d, _ := input.(map[string]any)
	if qs, ok := d["questions"].([]any); ok && len(qs) > 0 {
		if q, ok := qs[0].(map[string]any); ok {
			if s := str(q, "question"); s != "" {
				return s
			}
		}
	}
	return str(d, "question")
}

func parseQuestions(input any) []wire.QuestionSpec {
	d, _ := input.(map[string]any)
	qs, ok := d["questions"].([]any)
	if !ok || len(qs) == 0 || len(qs) > 4 {
		return nil
	}
	var out []wire.QuestionSpec
	for _, x := range qs {
		q, _ := x.(map[string]any)
		text := str(q, "question")
		if text == "" {
			return nil
		}
		spec := wire.QuestionSpec{Question: text, Header: str(q, "header"), Options: []wire.QuestionOption{}}
		spec.MultiSelect, _ = q["multiSelect"].(bool)
		if opts, ok := q["options"].([]any); ok {
			for _, o := range opts {
				om, _ := o.(map[string]any)
				if l := str(om, "label"); l != "" {
					spec.Options = append(spec.Options, wire.QuestionOption{Label: l, Description: str(om, "description")})
				}
			}
		}
		out = append(out, spec)
	}
	return out
}

// describe: título, resumen de una línea y acción completa para mostrar antes de confirmar.
func (h *Hub) describe(tool string, input any) (string, string, string) {
	d, _ := input.(map[string]any)
	pretty := ""
	if d != nil {
		if b, err := json.MarshalIndent(d, "", "  "); err == nil {
			pretty = string(b)
		}
	}
	t := tool
	if t == "" {
		t = h.say("Herramienta")
	}
	switch tool {
	case "ExitPlanMode":
		plan := str(d, "plan")
		first := h.say("Plan")
		if lines := strings.Split(plan, "\n"); plan != "" && lines[0] != "" {
			first = strings.TrimSpace(strings.ReplaceAll(lines[0], "#", ""))
		}
		return h.say("Aprobar plan"), first, plan
	case "Bash", "shell", "exec_command", "local_shell":
		cmd := str(d, "command")
		if arr, ok := d["command"].([]any); ok {
			var parts []string
			for _, x := range arr {
				parts = append(parts, fmt.Sprint(x))
			}
			cmd = strings.Join(parts, " ")
		}
		desc := str(d, "description")
		// Siempre el comando literal: la descripción la redacta el agente y podría no coincidir con lo que ejecuta.
		summary := cmd
		if summary == "" {
			summary = desc
		}
		full := h.say("Comando:\n{0}", cmd)
		if desc != "" {
			full += h.say("\n\nDescripción del agente (no verificada): {0}", desc)
		}
		return h.say("Ejecutar comando"), summary, full
	case "Edit", "MultiEdit", "Write", "apply_patch", "NotebookEdit":
		path := str(d, "file_path")
		if path == "" {
			path = str(d, "path")
		}
		title := h.say("Editar archivo")
		if tool == "Write" {
			title = h.say("Crear o sobrescribir archivo")
		}
		name := ProjectName(path)
		if path == "" {
			name = tool
		}
		return title, name, tool + "\n" + path + "\n\n" + pretty
	case "WebFetch":
		u := str(d, "url")
		return h.say("Abrir página web"), u, h.say("WebFetch\n{0}", u)
	}
	if strings.HasPrefix(tool, "mcp__") {
		var parts []string
		for _, p := range strings.Split(tool, "_") {
			if p != "" {
				parts = append(parts, p)
			}
		}
		if len(parts) > 2 {
			parts = parts[len(parts)-2:]
		}
		return h.say("Usar herramienta externa"), strings.Join(parts, " "), tool + "\n\n" + pretty
	}
	return h.say("Usar {0}", t), t, t + "\n\n" + pretty
}
