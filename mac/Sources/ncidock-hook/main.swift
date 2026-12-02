import Foundation
import DockCore

// ncidock-hook <claude|codex>
// Lo invocan los hooks oficiales de Claude Code y Codex. Lee el JSON del evento en stdin,
// lo filtra y lo pasa a NCI Dock Helper por un socket Unix local.
//
// Garantías:
//  - Si la app auxiliar no está abierta, termina en silencio con código 0 y sin salida:
//    el agente sigue con su flujo normal.
//  - Solo en PermissionRequest espera una respuesta. Imprime una decisión únicamente si la
//    persona la tomó en el dock. Si no hay decisión ("none") no imprime nada y el agente
//    muestra su propio diálogo. El hook nunca decide por sí mismo.

let args = CommandLine.arguments
let agent = args.count > 1 ? args[1].lowercased() : "claude"
guard agent == "claude" || agent == "codex" else { exit(0) }

let input = FileHandle.standardInput.readDataToEndOfFile()
guard let obj = try? JSONSerialization.jsonObject(with: input) as? [String: Any] else { exit(0) }
let event = (obj["hook_event_name"] as? String) ?? ""
let isDecisionEvent = event == "PermissionRequest"

guard let client = UnixSocketClient(path: HookIPC.socketPath, connectTimeoutMs: 300) else { exit(0) }

let envelope: [String: Any] = [
    "agent": agent,
    "wantsDecision": isDecisionEvent,
    "hookPid": Int(getpid()),
    "parentPid": Int(getppid()),
    "payload": HookIPC.filter(obj),
    "truncated": obj["tool_input"].map { HookIPC.isClipped($0) } ?? false,
]
guard let line = try? JSONSerialization.data(withJSONObject: envelope),
      client.sendLine(line) else { exit(0) }

guard isDecisionEvent else { exit(0) }

// Espera máxima: por debajo del timeout configurado en el hook (595 s).
client.setTimeout(ms: 590_000)
guard let reply = client.readLine(),
      let r = try? JSONSerialization.jsonObject(with: reply) as? [String: Any],
      let decision = r["decision"] as? String else { exit(0) }

func emit(_ o: [String: Any]) {
    if let d = try? JSONSerialization.data(withJSONObject: o) {
        FileHandle.standardOutput.write(d)
    }
}

let toolName = obj["tool_name"] as? String ?? ""
let toolInput = obj["tool_input"] as? [String: Any]

func allow(updatedInput: [String: Any]?) {
    var d: [String: Any] = ["behavior": "allow"]
    // Cambio de modo oficial, solo para esta sesión, cuando la persona lo eligió al aprobar. La app ya lo validó.
    if agent == "claude", let mode = r["mode"] as? String, ClaudeModes.all.contains(mode) {
        d["updatedPermissions"] = [["type": "setMode", "mode": mode, "destination": "session"]]
    }
    if let updatedInput { d["updatedInput"] = updatedInput }
    emit(["hookSpecificOutput": ["hookEventName": "PermissionRequest", "decision": d]])
}

switch decision {
case "allow":
    // ExitPlanMode exige devolver la entrada original junto con la aprobación.
    allow(updatedInput: agent == "claude" && toolName == "ExitPlanMode" ? toolInput : nil)
case "answer":
    // Solo Claude Code admite responder AskUserQuestion: entrada original + respuestas por texto de pregunta.
    if agent == "claude", toolName == "AskUserQuestion", var updated = toolInput,
       let questions = QuestionSpec.parse(updated), let answers = r["answers"] as? [String],
       QuestionSpec.validAnswers(answers, count: questions.count) {
        var map: [String: String] = [:]
        for (q, a) in zip(questions, answers) { map[q.question] = a }
        updated["answers"] = map
        allow(updatedInput: updated)
    }
case "deny":
    emit(["hookSpecificOutput": ["hookEventName": "PermissionRequest",
                                 "decision": ["behavior": "deny", "message": "Rechazado por la persona desde NCI Dock. / Denied by the user from NCI Dock."]]])
default:
    break // sin decisión: flujo normal del agente
}
exit(0)
