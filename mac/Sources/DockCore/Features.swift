import Foundation

/// Una decisión ya cerrada, para el historial del dock.
/// Quitar una sesión del panel del dock. Solo afecta a la lista del dock: no toca Claude ni Codex.
public enum Dismissal {
    /// Se permite si no está trabajando ni tiene un permiso o pregunta sin resolver.
    public static func allowed(state: AgentState, pendingKinds: [RequestKind]) -> Bool {
        state != .working && state != .permission && !pendingKinds.contains { $0 != .idle }
    }

    /// Eventos que llegan solos después de terminar (aviso de inactividad, cierre): no devuelven la sesión al panel.
    public static func keepsDismissed(event: String, notificationType: String?) -> Bool {
        event == "SessionEnd" || (event == "Notification" && (notificationType == "idle_prompt" || notificationType == "agent_needs_input"))
    }
}

public struct DecisionRecord: Codable, Equatable {
    public var id: String
    public var at: Double
    public var agent: AgentKind
    public var project: String
    public var title: String
    public var summary: String          // con secretos evidentes ocultos
    public var outcome: String          // allowed | denied | answered | elsewhere | expired
    public var via: String              // dock | mac | app
    public init(id: String, at: Double, agent: AgentKind, project: String, title: String, summary: String, outcome: String, via: String) {
        self.id = id; self.at = at; self.agent = agent; self.project = project; self.title = title
        self.summary = summary; self.outcome = outcome; self.via = via
    }
}

/// Oculta lo que parece una credencial antes de guardar un resumen en disco. Es una red de seguridad,
/// no una garantía: no puede reconocer cualquier secreto.
public enum Redactor {
    private static let rules: [(String, String)] = [
        (#"(?i)(["'][A-Za-z0-9_-]*(?:token|secret|passwd|password|api[_-]?key|access[_-]?key)[A-Za-z0-9_-]*["']\s*:\s*)("[^"]*"|'[^']*')"#, "$1\"•••\""),
        (#"(?i)\b(x-[a-z0-9-]*(?:auth|key|token|secret)[a-z0-9-]*\s*:\s*)[^\s'"]+"#, "$1•••"),
        (#"(\s(?:-u|--user)(?:\s+|=)["']?[^\s'":]+:)[^\s'"]+"#, "$1•••"),
        (#"\b(sshpass\s+-p\s*)("[^"]*"|'[^']*'|[^\s'"]+)"#, "$1•••"),
        (#"(?i)\b(authorization\s*:\s*)(bearer|basic|token)?\s*[^\s'"]+"#, "$1•••"),
        (#"(?i)\b(bearer)\s+[A-Za-z0-9._~+/=-]{8,}"#, "$1 •••"),
        (#"(?i)\b([A-Z0-9_]*(?:token|secret|passwd|password|api[_-]?key|access[_-]?key)[A-Z0-9_]*)(\s*[=:]\s*|\s+)("[^"]*"|'[^']*'|[^\s'"]+)"#, "$1$2•••"),
        (#"\b(sk|pk|rk|ghp|gho|ghs|github_pat|xox[abprs])[-_][A-Za-z0-9_-]{10,}"#, "•••"),
        (#"\beyJ[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{8,}\.[A-Za-z0-9_-]{4,}"#, "•••"),
        (#"\bAKIA[0-9A-Z]{16}\b"#, "•••"),
        (#"(?i)\b([a-z][a-z0-9+.-]*://)[^/\s:@]+:[^/\s@]+@"#, "$1•••@"),
        (#"(\s-p)(?=\S{6,})[^\s'"]+"#, "$1•••"),
    ]
    public static func mask(_ s: String) -> String {
        rules.reduce(s) { text, rule in
            text.replacingOccurrences(of: rule.0, with: rule.1, options: .regularExpression)
        }
    }
}

/// Enlace de videollamada de un evento del calendario. Solo servicios conocidos y por HTTPS.
public enum MeetingLink {
    private static let exactHosts: Set<String> = ["meet.google.com", "teams.microsoft.com", "teams.live.com"]
    private static let domains = ["zoom.us", "webex.com"]

    public static func isAllowed(_ url: URL) -> Bool {
        guard url.scheme?.lowercased() == "https", url.user == nil, url.password == nil,
              let host = url.host?.lowercased() else { return false }
        let path = url.path
        if exactHosts.contains(host) { return path.count > 1 }
        guard domains.contains(where: { host == $0 || host.hasSuffix("." + $0) }) else { return false }
        return ["/j/", "/my/", "/s/", "/meet/", "/join"].contains { path.contains($0) }
    }

    public static func find(in texts: [String?]) -> URL? {
        guard let detector = try? NSDataDetector(types: NSTextCheckingResult.CheckingType.link.rawValue) else { return nil }
        for case let text? in texts {
            let clipped = String(text.prefix(8000))
            for m in detector.matches(in: clipped, range: NSRange(clipped.startIndex..., in: clipped)) {
                if let u = m.url, isAllowed(u) { return u }
            }
        }
        return nil
    }
}

/// Botones que cambian según la app que está delante. Tabla cerrada: el teléfono solo envía identificadores
/// y el Mac decide la tecla.
public enum ContextCatalog {
    public struct Shortcut: Equatable {
        public let id: String, label: String
        public let keyCode: UInt16
        public let command: Bool, shift: Bool, control: Bool, option: Bool
        init(_ id: String, _ label: String, _ keyCode: UInt16, cmd: Bool = false, shift: Bool = false, ctrl: Bool = false, opt: Bool = false) {
            self.id = id; self.label = label; self.keyCode = keyCode; command = cmd; self.shift = shift; control = ctrl; option = opt
        }
    }
    public struct Profile: Equatable {
        public let id: String, title: String
        public let buttons: [Shortcut]
    }

    static let zoom = Profile(id: "zoom", title: trMark("Reunión · Zoom"), buttons: [
        Shortcut("mic", trMark("Micrófono"), 0, cmd: true, shift: true), Shortcut("cam", trMark("Cámara"), 9, cmd: true, shift: true)])
    static let meet = Profile(id: "meet", title: trMark("Reunión · Google Meet"), buttons: [
        Shortcut("mic", trMark("Micrófono"), 2, cmd: true), Shortcut("cam", trMark("Cámara"), 14, cmd: true)])
    static let teams = Profile(id: "teams", title: trMark("Reunión · Teams"), buttons: [
        Shortcut("mic", trMark("Micrófono"), 46, cmd: true, shift: true), Shortcut("cam", trMark("Cámara"), 31, cmd: true, shift: true)])
    static let youtube = Profile(id: "youtube", title: trMark("Video · YouTube"), buttons: [
        Shortcut("back", "−10 s", 38), Shortcut("play", trMark("Play/Pausa"), 40), Shortcut("fwd", "+10 s", 37),
        Shortcut("full", trMark("Pantalla completa"), 3), Shortcut("subs", trMark("Subtítulos"), 8), Shortcut("mute", trMark("Silencio"), 46)])
    static let netflix = Profile(id: "netflix", title: trMark("Video · Netflix"), buttons: [
        Shortcut("back", "−10 s", 123), Shortcut("play", trMark("Play/Pausa"), 49), Shortcut("fwd", "+10 s", 124),
        Shortcut("full", trMark("Pantalla completa"), 3), Shortcut("mute", trMark("Silencio"), 46)])
    static let vscode = Profile(id: "vscode", title: trMark("Programación · VS Code"), buttons: [
        Shortcut("palette", trMark("Comandos"), 35, cmd: true, shift: true), Shortcut("open", trMark("Abrir archivo"), 35, cmd: true),
        Shortcut("save", trMark("Guardar"), 1, cmd: true), Shortcut("terminal", trMark("Terminal"), 50, ctrl: true),
        Shortcut("sidebar", trMark("Barra lateral"), 11, cmd: true), Shortcut("search", trMark("Buscar"), 3, cmd: true, shift: true)])

    public static let all = [zoom, meet, teams, youtube, netflix, vscode]

    private static let browsers: Set<String> = ["com.google.Chrome", "com.google.Chrome.canary", "com.microsoft.edgemac", "com.brave.Browser",
        "company.thebrowser.Browser", "com.vivaldi.Vivaldi", "com.apple.Safari", "org.mozilla.firefox"]
    public static func isBrowser(_ bundle: String) -> Bool { browsers.contains(bundle) }

    public static func profile(bundleId: String, windowTitle: String?) -> Profile? {
        switch bundleId {
        case "us.zoom.xos": return zoom
        case "com.microsoft.teams2", "com.microsoft.teams": return teams
        case "com.microsoft.VSCode": return vscode
        default: break
        }
        guard isBrowser(bundleId), let title = windowTitle else { return nil }
        // La pestaña de una llamada se titula «Meet – código» o «Meet: nombre».
        if title.range(of: #"^(\(\d+\) )?Meet\s*[-–—:]"#, options: .regularExpression) != nil { return meet }
        if title.range(of: #" [-–—] YouTube( [-–—]|$)"#, options: .regularExpression) != nil { return youtube }
        if title.range(of: #"^(\(\d+\) )?Netflix( [-–—]|$)"#, options: .regularExpression) != nil { return netflix }
        return nil
    }
}

public struct ContextButton: Codable, Equatable {
    public var id: String
    public var label: String
    public init(id: String, label: String) { self.id = id; self.label = label }
}

public struct ContextState: Codable, Equatable {
    public var id: String
    public var title: String
    public var buttons: [ContextButton]
    public init(_ p: ContextCatalog.Profile) { id = p.id; title = p.title; buttons = p.buttons.map { ContextButton(id: $0.id, label: $0.label) } }
}
