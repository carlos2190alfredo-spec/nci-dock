import Foundation
import AppKit
import CoreGraphics
import CryptoKit
import DockCore
import Darwin

/// Recibe eventos de los hooks oficiales (vía `ncidock-hook`) por un socket Unix local
/// y los traduce a sesiones y solicitudes del tablero.
final class AgentHub {
    static let shared = AgentHub()
    private let store = DockStore.shared
    private var listenFD: Int32 = -1
    /// Hooks PermissionRequest que siguen esperando respuesta: requestId -> conexión.
    private var waiting: [String: WaitingHook] = [:]
    private(set) var lastEventAt: [AgentKind: Double] = [:]
    /// Título y acción completa de cada permiso en el idioma del Mac.
    private(set) var macText: [String: (title: String, full: String)] = [:]

    final class WaitingHook {
        let fd: Int32
        var source: DispatchSourceRead?
        var deadline: DispatchWorkItem?
        init(fd: Int32) { self.fd = fd }
        func reply(_ decision: String, answers: [String]? = nil, mode: String? = nil) {
            source?.cancel(); source = nil
            deadline?.cancel()
            var o: [String: Any] = ["decision": decision]
            if let answers { o["answers"] = answers }
            if let mode { o["mode"] = mode }
            var data = (try? JSONSerialization.data(withJSONObject: o)) ?? Data("{\"decision\":\"none\"}".utf8)
            data.append(0x0A)
            data.withUnsafeBytes { p in
                var off = 0
                while off < data.count {
                    let n = write(fd, p.baseAddress! + off, data.count - off)
                    if n <= 0 { break }
                    off += n
                }
            }
            close(fd)
        }
    }

    // MARK: socket

    func start() {
        let path = HookIPC.socketPath
        try? FileManager.default.createDirectory(at: HookIPC.supportDir, withIntermediateDirectories: true)
        chmod(HookIPC.supportDir.path, 0o700)
        unlink(path)
        listenFD = socket(AF_UNIX, SOCK_STREAM, 0)
        var addr = sockaddr_un()
        addr.sun_family = sa_family_t(AF_UNIX)
        let bytes = Array(path.utf8)
        guard bytes.count < MemoryLayout.size(ofValue: addr.sun_path) else { Log.info("hook socket path too long"); close(listenFD); listenFD = -1; return }
        withUnsafeMutableBytes(of: &addr.sun_path) { buf in
            for (i, b) in bytes.enumerated() { buf[i] = b }
            buf[bytes.count] = 0
        }
        let r = withUnsafePointer(to: &addr) {
            $0.withMemoryRebound(to: sockaddr.self, capacity: 1) { bind(listenFD, $0, socklen_t(MemoryLayout<sockaddr_un>.size)) }
        }
        guard r == 0, listen(listenFD, 32) == 0 else { Log.info("hook socket bind failed errno=\(errno)"); return }
        chmod(path, 0o600)
        Log.info("hook socket ready")
        let fd = listenFD
        Thread.detachNewThread { [weak self] in
            while true {
                let c = accept(fd, nil, nil)
                if c < 0 { if errno == EINTR { continue }; break }
                var nosig: Int32 = 1
                setsockopt(c, SOL_SOCKET, SO_NOSIGPIPE, &nosig, socklen_t(MemoryLayout<Int32>.size))
                // Solo procesos del mismo usuario (el socket ya es 0600; se verifica además el uid).
                var uid: uid_t = 0, gid: gid_t = 0
                if getpeereid(c, &uid, &gid) != 0 || uid != getuid() { close(c); continue }
                var tv = timeval(tv_sec: 2, tv_usec: 0)
                setsockopt(c, SOL_SOCKET, SO_RCVTIMEO, &tv, socklen_t(MemoryLayout<timeval>.size))
                guard let line = Self.readLine(c) else { close(c); continue }
                DispatchQueue.main.async { self?.handle(line: line, fd: c) }
            }
        }
    }

    private static func readLine(_ fd: Int32) -> Data? {
        var out = Data(); var b: UInt8 = 0
        while out.count < 262_144 {
            let n = read(fd, &b, 1)
            if n <= 0 { return out.isEmpty ? nil : out }
            if b == 0x0A { return out }
            out.append(b)
        }
        return out
    }

    // MARK: eventos

    func handle(line: Data, fd: Int32) {
        guard let env = try? JSONSerialization.jsonObject(with: line) as? [String: Any],
              let agentRaw = env["agent"] as? String, let agent = AgentKind(rawValue: agentRaw), agent != .chatgpt,
              let p = env["payload"] as? [String: Any] else { Log.info("hook envelope rejected bytes=\(line.count)"); close(fd); return }
        let wantsDecision = env["wantsDecision"] as? Bool ?? false
        let parentPid = env["parentPid"] as? Int ?? 0
        let event = p["hook_event_name"] as? String ?? ""
        let sessionId = p["session_id"] as? String ?? "?"
        let cwd = p["cwd"] as? String ?? ""
        let key = "\(agent.rawValue):\(sessionId)"
        let t = now()
        lastEventAt[agent] = t
        Log.info("hook \(agent.rawValue) \(event) session=\(sessionId.prefix(8))")

        if store.dismissed.contains(key),
           Dismissal.keepsDismissed(event: event, notificationType: p["notification_type"] as? String) {
            if wantsDecision { reply(fd: fd, "none") } else { close(fd) }
            return
        }

        var s = store.agent(key) ?? AgentSession(key: key, agent: agent, sessionId: sessionId,
                                                 project: Self.projectName(cwd), cwd: cwd, state: .unknown,
                                                 lastActivity: t, lastEvent: event, source: "hook")
        if !cwd.isEmpty, s.cwd != cwd { s.cwd = cwd; s.project = Self.projectName(cwd) }
        let previousActivity = s.lastActivity
        s.lastActivity = t
        s.lastEvent = event
        if s.surface == nil { s.surface = Surface.detect(agent: agent, parentPid: parentPid) }
        if let level = (p["effort"] as? [String: Any])?["level"] as? String { s.effort = level.truncated(12) }
        if let mode = p["permission_mode"] as? String { s.mode = mode.truncated(20) }
        if let model = p["model"] as? String { s.model = model.truncated(40) }
        if event == "Stop" || event == "SessionStart" { UsageService.shared.refreshSoon() }
        let truncated = env["truncated"] as? Bool ?? false

        let toolName = p["tool_name"] as? String
        let toolInput = p["tool_input"]

        switch event {
        case "SessionStart":
            s.state = .finished; s.detail = trd("Sesión iniciada")
        case "UserPromptSubmit":
            s.state = .working; s.detail = trd("Procesando tu mensaje")
            // Un mensaje escrito mientras trabaja no reinicia el reloj. Tras una interrupción no llega «Stop»:
            // si la sesión no estaba en marcha o llevaba 10 min callada, es un turno nuevo.
            let ongoing = [.working, .permission, .waitingInput].contains(store.agent(key)?.state ?? .unknown) && t - previousActivity < 600
            if s.turnStartedAt == nil || !ongoing { s.turnStartedAt = t }
            s.doneAt = nil; s.turnSec = nil
            resolveSession(key, kinds: [.question, .idle], as: .resolvedElsewhere)
            // Permisos rechazados o interrumpidos: su hook ya no existe.
            for r in store.pendingRequests(session: key) where r.kind == .permission && waiting[r.id] == nil {
                store.setRequestStatus(r.id, .resolvedElsewhere)
            }
        case "PreToolUse":
            s.state = .working; s.detail = toolName.map { trd("Usando {0}", $0) }
            if let toolName, toolName == "AskUserQuestion" || toolName == "request_user_input" {
                s.state = .waitingInput
                let q = Self.questionText(toolInput) ?? trd("El agente te hizo una pregunta")
                addRequest(agent: agent, session: s, kind: .question, title: trd("Pregunta"), toolName: toolName,
                           summary: q, full: q, fd: nil, inputHash: Self.hash(toolName, toolInput), questions: QuestionSpec.parse(toolInput))
            }
        case "PostToolUse", "PostToolUseFailure":
            s.state = .working; s.detail = toolName.map { trd("Usó {0}", $0) }
            resolveMatching(key, toolName: toolName, input: toolInput)
            // Si queda otro permiso esperando, la sesión no deja de pedirlo porque terminó una orden distinta.
            if store.pendingRequests(session: key).contains(where: { $0.kind == .permission && waiting[$0.id] != nil }) { s.state = .permission }
            if toolName == "AskUserQuestion" || toolName == "request_user_input" {
                resolveSession(key, kinds: [.question], as: .resolvedElsewhere)
            }
        case "PermissionRequest" where toolName == "AskUserQuestion" || toolName == "request_user_input":
            // Una pregunta al usuario no es un permiso: se muestra como pregunta y se contesta en la app.
            s.state = .waitingInput
            let q = Self.questionText(toolInput) ?? trd("El agente te hizo una pregunta")
            let specs = truncated ? nil : QuestionSpec.parse(toolInput)
            store.upsertAgent(s)
            addRequest(agent: agent, session: s, kind: .question, title: trd("Pregunta"), toolName: toolName, summary: q, full: q,
                       fd: wantsDecision ? fd : nil, inputHash: Self.hash(toolName, toolInput), questions: specs)
            return // fd gestionado por addRequest
        case "PermissionRequest":
            s.state = .permission
            var (title, summary, full) = Self.describe(tool: toolName, input: toolInput)
            // Copia en el idioma del Mac para su ventana de aprobación.
            var local = Self.describe(tool: toolName, input: toolInput, forDock: false)
            let incomplete = truncated || full.count > 4000
            if incomplete { full = trd("⚠ La acción es demasiado larga para mostrarse completa. Revísala y decídela en la app.\n\n") + full; local.2 = tr("⚠ La acción es demasiado larga para mostrarse completa. Revísala y decídela en la app.\n\n") + local.2 }
            macText["\(key)#\(Self.hash(toolName, toolInput))"] = (local.0, local.2)
            store.upsertAgent(s)
            addRequest(agent: agent, session: s, kind: .permission, title: title, toolName: toolName,
                       summary: summary, full: full, fd: wantsDecision ? fd : nil, inputHash: Self.hash(toolName, toolInput),
                       incomplete: incomplete)
            return // fd gestionado por addRequest
        case "PermissionDenied":
            // Solo la solicitud denegada: las demás de la sesión siguen esperando.
            let deniedId = "\(key)#\(Self.hash(toolName, toolInput))"
            if store.request(deniedId)?.status == .pending {
                if let w = waiting.removeValue(forKey: deniedId) { w.reply("none") }
                store.setRequestStatus(deniedId, .resolvedElsewhere)
            }
            s.state = .working
        case "Notification":
            let type = p["notification_type"] as? String ?? ""
            let msg = (p["message"] as? String ?? "").truncated(200)
            if type == "permission_prompt" && (msg.contains("AskUserQuestion") || msg.contains("request_user_input")) {
                s.state = .waitingInput
                if store.pendingRequests(session: key).first(where: { $0.kind == .question }) == nil {
                    addRequest(agent: agent, session: s, kind: .question, title: trd("Pregunta"), toolName: "AskUserQuestion",
                               summary: trd("El agente te hizo una pregunta"), full: msg, fd: nil)
                }
            } else if type == "permission_prompt" {
                s.state = .permission
                if store.pendingRequests(session: key).first(where: { $0.kind == .permission }) == nil {
                    addRequest(agent: agent, session: s, kind: .permission, title: trd("Permiso solicitado"), toolName: nil,
                               summary: msg.isEmpty ? trd("El agente necesita tu permiso") : msg, full: msg, fd: nil)
                }
            } else if type == "idle_prompt" || type == "agent_needs_input" {
                s.state = .waitingInput; s.detail = trd("Esperando tu respuesta")
                if store.pendingRequests(session: key).isEmpty {
                    addRequest(agent: agent, session: s, kind: .idle, title: trd("Esperando tu respuesta"), toolName: nil,
                               summary: msg.isEmpty ? trd("El agente espera tu siguiente mensaje") : msg, full: msg, fd: nil)
                }
            } else if type.hasPrefix("elicitation") {
                s.state = .waitingInput
                addRequest(agent: agent, session: s, kind: .question, title: trd("Pregunta"), toolName: nil,
                           summary: msg.isEmpty ? trd("El agente necesita un dato") : msg, full: msg, fd: nil)
            }
        case "Stop", "Interrupt", "StopFailure":
            s.state = .finished; s.detail = event == "Stop" ? trd("Turno terminado") : trd("Turno interrumpido")
            if event == "Stop", let start = s.turnStartedAt { s.doneAt = t; s.turnSec = (t - start).rounded() }
            s.turnStartedAt = nil
            resolveSession(key, kinds: [.permission, .question, .idle], as: .resolvedElsewhere)
        case "SessionEnd":
            s.state = .disconnected; s.detail = trd("Sesión cerrada")
            resolveSession(key, kinds: [.permission, .question, .idle], as: .resolvedElsewhere)
        default:
            break
        }
        store.upsertAgent(s)
        if wantsDecision { reply(fd: fd, "none") } else { close(fd) }
    }

    private func reply(fd: Int32, _ d: String) {
        let line = "{\"decision\":\"\(d)\"}\n"
        _ = line.withCString { write(fd, $0, strlen($0)) }
        close(fd)
    }

    private func addRequest(agent: AgentKind, session s: AgentSession, kind: RequestKind, title: String, toolName: String?,
                            summary: String, full: String, fd: Int32?, inputHash: String? = nil,
                            questions: [QuestionSpec]? = nil, incomplete: Bool = false) {
        // Deduplicación: misma sesión + misma herramienta + misma entrada => una sola tarjeta.
        let id: String
        if let inputHash {
            id = "\(s.key)#\(inputHash)"
        } else {
            id = "\(s.key)#\(kind.rawValue)"
        }
        // Un aviso sin hook (fd nil) nunca suelta el hook que ya espera la decisión de esa misma solicitud.
        if let existing = store.request(id), existing.status == .pending, fd == nil { return }
        if let old = waiting.removeValue(forKey: id) { old.reply("none") }

        // La misma solicitud puede llegar primero por el aviso (sin hook) y después por el hook: queda una sola tarjeta, la que se puede decidir.
        if fd != nil, kind == .permission {
            for dup in store.pendingRequests(session: s.key) where dup.kind == .permission && dup.id != id && waiting[dup.id] == nil && dup.id == "\(s.key)#permission" {
                store.dropRequest(dup.id)
            }
        }
        var decidable = false
        var why: String? = fd == nil ? "noHook" : nil
        var holdSeconds: Double = 0
        // Claude admite decidir permisos y responder preguntas; Codex solo permisos.
        let answerable = kind == .permission ? true : (kind == .question && agent == .claude && questions != nil)
        if let fd, answerable {
            switch agent {
            case .claude:
                // En Desktop/VS Code el diálogo oficial se muestra en paralelo: «gana el primero que decide».
                decidable = Prefs.claudeDockDecisions
                if !decidable { why = "off" }
                holdSeconds = 585
            case .codex:
                // En Codex el aviso del Mac espera al hook: solo se retiene si el Mac está inactivo.
                decidable = Prefs.codexHoldAlways || (Prefs.codexHoldWhenIdle && Self.macIdleSeconds() > 60)
                if !decidable { why = "codexBusy" }
                holdSeconds = Prefs.codexHoldAlways ? 585 : Prefs.codexHoldSeconds
            case .chatgpt:
                break   // no tiene hooks
            }
            if decidable {
                let w = WaitingHook(fd: fd)
                let src = DispatchSource.makeReadSource(fileDescriptor: fd, queue: .main)
                src.setEventHandler { [weak self] in
                    // El hook se cerró (el agente resolvió por su cuenta o lo terminó).
                    var b: UInt8 = 0
                    if recv(fd, &b, 1, MSG_PEEK) <= 0 {
                        src.cancel()
                        if self?.waiting.removeValue(forKey: id) != nil {
                            close(fd)
                            self?.store.markNotDecidable(id, why: "closed")
                        }
                    }
                }
                src.resume()
                w.source = src
                let dl = DispatchWorkItem { [weak self] in
                    guard let self, let w = self.waiting.removeValue(forKey: id) else { return }
                    w.reply("none")
                    self.store.markNotDecidable(id, why: "expired") // sigue visible: ahora se resuelve en la app oficial
                }
                w.deadline = dl
                DispatchQueue.main.asyncAfter(deadline: .now() + holdSeconds, execute: dl)
                waiting[id] = w
            } else {
                reply(fd: fd, "none")
            }
        } else if let fd {
            reply(fd: fd, "none")
        }

        var r = PendingRequest(id: id, agent: agent, sessionKey: s.key, sessionId: s.sessionId, project: s.project, cwd: s.cwd,
                               kind: kind, title: title, toolName: toolName, summary: summary.truncated(160),
                               fullAction: full.truncated(4000), createdAt: now(), status: .pending,
                               canDecideFromDock: decidable, openTarget: OpenRouter.target(agent: agent, surface: s.surface, sessionId: s.sessionId))
        r.questions = questions
        r.partial = incomplete ? true : nil
        r.why = decidable ? nil : why
        r.safeSummary = Redactor.mask(summary).truncated(120)
        store.putRequest(r)
        Log.info("request \(kind.rawValue) agent=\(agent.rawValue) decidable=\(decidable)\(decidable ? "" : " why=\(why ?? "other")")")
    }

    private func resolveSession(_ key: String, kinds: Set<RequestKind>, as st: RequestStatus) {
        for r in store.pendingRequests(session: key) where kinds.contains(r.kind) {
            if let w = waiting.removeValue(forKey: r.id) { w.reply("none") }
            store.setRequestStatus(r.id, st)
        }
    }

    /// La herramienta ya se ejecutó: se cierra solo la solicitud que corresponde a esa ejecución.
    private func resolveMatching(_ key: String, toolName: String?, input: Any?) {
        guard let id = RequestMatching.resolved(by: toolName, exactId: "\(key)#\(Self.hash(toolName, input))",
                                                pending: store.pendingRequests(session: key)) else { return }
        if let w = waiting.removeValue(forKey: id) { w.reply("none") }
        store.setRequestStatus(id, .resolvedElsewhere)
    }

    // MARK: decisión desde el dock

    enum DecisionResult { case sent, notDecidable, notFound }

    /// Entrega la decisión que la persona tomó en el dock al hook oficial que la espera.
    func decide(requestId: String, allow: Bool, mode: String? = nil, via: String = "mac") -> DecisionResult {
        guard let r = store.request(requestId), r.status == .pending else { return .notFound }
        guard r.kind == .permission, r.canDecideFromDock, let w = waiting.removeValue(forKey: requestId) else { return .notDecidable }
        // El modo solo acompaña a una aprobación de Claude, y «omitir permisos» exige autorización previa en el Mac.
        let chosen = allow && r.agent == .claude ? mode.flatMap { ClaudeModes.isAllowed($0, bypassEnabled: Prefs.allowBypass) ? $0 : nil } : nil
        w.reply(allow ? "allow" : "deny", mode: chosen)
        if let chosen { Log.info("mode change requested with approval mode=\(chosen)") }
        store.setRequestStatus(requestId, allow ? .allowed : .denied, via: via)
        if var s = store.agent(r.sessionKey) {
            s.state = .working
            s.detail = allow ? trd("Aprobado desde el dock") : trd("Rechazado desde el dock")
            s.lastActivity = now()
            store.upsertAgent(s)
        }
        Log.info("decision from dock agent=\(r.agent.rawValue) allow=\(allow)")
        return .sent
    }

    /// Entrega a Claude Code las respuestas elegidas por la persona.
    func answer(requestId: String, answers: [String], via: String = "mac") -> DecisionResult {
        guard let r = store.request(requestId), r.status == .pending else { return .notFound }
        guard r.kind == .question, r.canDecideFromDock, let qs = r.questions,
              QuestionSpec.validAnswers(answers, count: qs.count), let w = waiting.removeValue(forKey: requestId) else { return .notDecidable }
        w.reply("answer", answers: answers)
        store.setRequestStatus(requestId, .allowed, via: via)
        if var s = store.agent(r.sessionKey) {
            s.state = .working; s.detail = trd("Respondido desde el dock"); s.lastActivity = now()
            store.upsertAgent(s)
        }
        Log.info("question answered from dock")
        return .sent
    }

    /// Deja de retener la solicitud: el agente muestra su propio diálogo.
    func release(requestId: String) {
        guard let w = waiting.removeValue(forKey: requestId) else { return }
        w.reply("none")
        store.markNotDecidable(requestId)
    }

    // MARK: utilidades

    static func projectName(_ cwd: String) -> String {
        let n = (cwd as NSString).lastPathComponent
        return n.isEmpty ? trMark("Sin proyecto") : n   // sirve de clave en las estadísticas
    }

    static func hash(_ tool: String?, _ input: Any?) -> String {
        var d = Data((tool ?? "").utf8)
        var input = input
        if var d = input as? [String: Any], d["command"] != nil { d.removeValue(forKey: "description"); input = d }
        if let input, JSONSerialization.isValidJSONObject(input),
           let j = try? JSONSerialization.data(withJSONObject: input, options: [.sortedKeys]) { d.append(j) }
        return DockCrypto.sha256(d).prefix(6).map { String(format: "%02x", $0) }.joined()
    }

    static func questionText(_ input: Any?) -> String? {
        guard let d = input as? [String: Any] else { return nil }
        if let qs = d["questions"] as? [[String: Any]], let q = qs.first?["question"] as? String { return q }
        if let q = d["question"] as? String { return q }
        return nil
    }

    /// Título, resumen de una línea y acción completa para mostrar antes de confirmar.
    static func describe(tool: String?, input: Any?, forDock: Bool = true) -> (String, String, String) {
        func say(_ key: String, _ args: Any...) -> String {
            let template = forDock ? trd(key) : tr(key)
            return I18n.format(template, args)
        }
        let d = input as? [String: Any] ?? [:]
        let full: String = {
            if JSONSerialization.isValidJSONObject(d), let j = try? JSONSerialization.data(withJSONObject: d, options: [.prettyPrinted, .sortedKeys]) {
                return String(data: j, encoding: .utf8) ?? ""
            }
            return ""
        }()
        let t = tool ?? say(trMark("Herramienta"))
        switch t {
        case "ExitPlanMode":
            let plan = d["plan"] as? String ?? ""
            let first = plan.split(separator: "\n").first.map(String.init) ?? say(trMark("Plan"))
            return (say(trMark("Aprobar plan")), first.replacingOccurrences(of: "#", with: "").trimmingCharacters(in: .whitespaces), plan)
        case "Bash", "shell", "exec_command", "local_shell":
            let cmd = (d["command"] as? String) ?? ((d["command"] as? [String])?.joined(separator: " ")) ?? ""
            let desc = d["description"] as? String
            // Siempre el comando literal: la descripción la redacta el agente y podría no coincidir con lo que ejecuta.
            return (say(trMark("Ejecutar comando")), cmd.isEmpty ? (desc ?? "") : cmd,
                    say(trMark("Comando:\n{0}"), cmd) + (desc.map { say(trMark("\n\nDescripción del agente (no verificada): {0}"), $0) } ?? ""))
        case "Edit", "MultiEdit", "Write", "apply_patch", "NotebookEdit":
            let path = (d["file_path"] as? String) ?? (d["path"] as? String) ?? ""
            return (t == "Write" ? say(trMark("Crear o sobrescribir archivo")) : say(trMark("Editar archivo")),
                    path.isEmpty ? t : (path as NSString).lastPathComponent, "\(t)\n\(path)\n\n\(full)")
        case "WebFetch":
            let url = d["url"] as? String ?? ""
            return (say(trMark("Abrir página web")), url, say(trMark("WebFetch\n{0}"), url))
        default:
            if t.hasPrefix("mcp__") {
                let parts = t.split(separator: "_").filter { !$0.isEmpty }
                return (say(trMark("Usar herramienta externa")), parts.suffix(2).joined(separator: " "), "\(t)\n\n\(full)")
            }
            return (say(trMark("Usar {0}"), t), t, "\(t)\n\n\(full)")
        }
    }

    static func macIdleSeconds() -> Double {
        CGEventSource.secondsSinceLastEventType(.combinedSessionState, eventType: CGEventType(rawValue: ~0)!)
    }
}

/// Superficie de origen (escritorio, VS Code, terminal), deducida de la ruta del proceso padre.
enum Surface {
    static func detect(agent: AgentKind, parentPid: Int) -> String? {
        var pid = pid_t(parentPid)
        for _ in 0..<5 where pid > 1 {
            var buf = [CChar](repeating: 0, count: 4096)
            if proc_pidpath(pid, &buf, UInt32(buf.count)) > 0 {
                let path = String(cString: buf)
                if path.contains("/.vscode/extensions/") || path.contains("Visual Studio Code") { return "vscode" }
                if path.contains("/.cursor/extensions/") { return "cursor" }
                if path.contains("Application Support/Claude/claude-code") || path.contains("/Claude.app/") { return "desktop" }
                if path.contains("/ChatGPT.app/") { return "desktop" }
                if path.hasSuffix("/Terminal") || path.contains("iTerm") || path.contains("Ghostty") || path.contains("Warp") { return "terminal" }
            }
            var info = proc_bsdinfo()
            let n = proc_pidinfo(pid, PROC_PIDTBSDINFO, 0, &info, Int32(MemoryLayout<proc_bsdinfo>.size))
            if n <= 0 { break }
            pid = pid_t(info.pbi_ppid)
        }
        return nil
    }
}

/// Destino al tocar una solicitud. Solo enlaces fijos; nada proviene del teléfono.
enum OpenRouter {
    /// codex://threads/<id> está documentado; se marca «exacto» solo cuando se verificó en este Mac
    /// que session_id del hook abre ese hilo (prefs: codexThreadLinkVerified).
    static func target(agent: AgentKind, surface: String?, sessionId: String) -> OpenTarget {
        switch agent {
        case .chatgpt:
            return OpenTarget(precision: "app", label: trMark("Abrir Codex"))
        case .codex:
            if UserDefaults.standard.bool(forKey: "codexThreadLinkVerified"), surface == "desktop" || surface == nil {
                return OpenTarget(precision: "exact", label: trMark("Abrir solicitud"))
            }
            return OpenTarget(precision: "app", label: surface == "vscode" ? trMark("Abrir VS Code") : trMark("Abrir Codex"))
        case .claude:
            return OpenTarget(precision: "app", label: surface == "vscode" ? trMark("Abrir VS Code") : trMark("Abrir Claude"))
        }
    }

    static func open(_ r: PendingRequest, surface: String?) -> Bool {
        let ws = NSWorkspace.shared
        func app(_ bundle: String) -> Bool {
            guard let url = ws.urlForApplication(withBundleIdentifier: bundle) else { return false }
            ws.openApplication(at: url, configuration: NSWorkspace.OpenConfiguration())
            return true
        }
        if surface == "vscode" { return app("com.microsoft.VSCode") }
        switch r.agent {
        case .chatgpt:
            return app("com.openai.codex")
        case .codex:
            if r.openTarget.precision == "exact", let id = r.sessionId.addingPercentEncoding(withAllowedCharacters: .urlPathAllowed),
               let u = URL(string: "codex://threads/\(id)") {
                return ws.open(u)
            }
            return app("com.openai.codex")
        case .claude:
            return app("com.anthropic.claudefordesktop")
        }
    }
}
