// ncidock-hook <claude|codex>: lo invocan los hooks oficiales de Claude Code y Codex. Lee el evento por la entrada
// estándar, lo filtra y se lo pasa a NCI Dock por el puerto local.
//
// Garantías:
//   - Si NCI Dock no está abierto, termina en silencio con código 0 y sin salida: el agente sigue su flujo normal.
//   - Solo en PermissionRequest espera una respuesta, y solo escribe una decisión si la persona la tomó en el dock.
//     Sin decisión no escribe nada y el agente muestra su propio diálogo. El hook nunca decide por sí mismo.
package main

import (
	"encoding/json"
	"io"
	"os"
	"strings"
	"time"

	"ncidock/internal/hookipc"
	"ncidock/internal/paths"
)

func main() {
	agent := "claude"
	if len(os.Args) > 1 {
		agent = strings.ToLower(os.Args[1])
	}
	if agent != "claude" && agent != "codex" {
		return
	}
	input, err := io.ReadAll(io.LimitReader(os.Stdin, 4<<20))
	if err != nil {
		return
	}
	var obj map[string]any
	if json.Unmarshal(input, &obj) != nil {
		return
	}
	event, _ := obj["hook_event_name"].(string)
	wants := event == "PermissionRequest"
	truncated := false
	if ti, ok := obj["tool_input"]; ok {
		truncated = hookipc.IsClipped(ti, 0)
	}
	// Espera máxima: por debajo del timeout configurado en el hook (595 s).
	reply, ok := hookipc.Client(paths.Dir(), agent, obj, truncated, wants, 590*time.Second)
	if !ok || !wants || reply == nil {
		return
	}
	decision, _ := reply["decision"].(string)
	toolName, _ := obj["tool_name"].(string)
	toolInput, _ := obj["tool_input"].(map[string]any)
	emit := func(d map[string]any) {
		b, _ := json.Marshal(map[string]any{"hookSpecificOutput": map[string]any{"hookEventName": "PermissionRequest", "decision": d}})
		os.Stdout.Write(b)
	}
	switch decision {
	case "allow":
		d := map[string]any{"behavior": "allow"}
		// ExitPlanMode exige devolver la entrada original junto con la aprobación.
		if agent == "claude" && toolName == "ExitPlanMode" && toolInput != nil {
			d["updatedInput"] = toolInput
		}
		emit(d)
	case "answer":
		// Solo Claude Code admite responder AskUserQuestion: entrada original + respuestas por texto de pregunta.
		qs, _ := toolInput["questions"].([]any)
		raw, _ := reply["answers"].([]any)
		if agent != "claude" || toolName != "AskUserQuestion" || toolInput == nil || len(qs) == 0 || len(qs) != len(raw) {
			return
		}
		answers := map[string]string{}
		for i, q := range qs {
			qm, _ := q.(map[string]any)
			text, _ := qm["question"].(string)
			a, _ := raw[i].(string)
			if text == "" || strings.TrimSpace(a) == "" {
				return
			}
			answers[text] = a
		}
		toolInput["answers"] = answers
		emit(map[string]any{"behavior": "allow", "updatedInput": toolInput})
	case "deny":
		emit(map[string]any{"behavior": "deny", "message": "Rechazado por la persona desde NCI Dock. / Denied by the user from NCI Dock."})
	}
}
