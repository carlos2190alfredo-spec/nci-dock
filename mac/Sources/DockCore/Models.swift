import Foundation

// Modelos que viajan al teléfono. Mantener sincronizado con android/.../model/Models.kt

/// `chatgpt` = conversación en la nube de la app ChatGPT: solo se conoce su actividad, no admite órdenes ni hooks.
public enum AgentKind: String, Codable { case claude, codex, chatgpt }

public enum AgentState: String, Codable {
    case working          // trabajando
    case waitingInput     // esperando respuesta
    case permission       // permiso solicitado
    case finished         // finalizado (turno terminado)
    case disconnected     // sesión terminada / hook ausente
    case unknown          // estado desconocido
    case recent           // hubo cambios hace poco; la fuente no dice si sigue en curso
}

public struct AgentSession: Codable, Equatable {
    public var key: String              // agent:sessionId
    public var agent: AgentKind
    public var sessionId: String
    public var project: String          // nombre de la carpeta de trabajo
    public var cwd: String
    public var state: AgentState
    public var lastActivity: Double     // epoch segundos
    public var lastEvent: String        // evento de hook que fijó el estado
    public var source: String           // "hook" — origen del dato
    public var detail: String?          // texto breve (p. ej. herramienta en uso)
    public var surface: String?         // desktop | vscode | terminal | cursor (deducido del proceso padre)
    public var effort: String? = nil    // nivel de razonamiento que informa el hook (solo Claude Code)
    public var mode: String? = nil      // modo de permisos que informa el hook (permission_mode)
    public var model: String? = nil
    public var turnStartedAt: Double? = nil
    public var doneAt: Double? = nil    // cuándo terminó bien el último turno
    public var turnSec: Double? = nil   // cuánto duró
    public init(key: String, agent: AgentKind, sessionId: String, project: String, cwd: String, state: AgentState, lastActivity: Double, lastEvent: String, source: String, detail: String? = nil) {
        self.key = key; self.agent = agent; self.sessionId = sessionId; self.project = project; self.cwd = cwd
        self.state = state; self.lastActivity = lastActivity; self.lastEvent = lastEvent; self.source = source; self.detail = detail
    }
}

public enum RequestKind: String, Codable { case permission, question, idle }
public enum RequestStatus: String, Codable { case pending, allowed, denied, resolvedElsewhere, expired }

public struct PendingRequest: Codable, Equatable {
    public var id: String
    public var agent: AgentKind
    public var sessionKey: String
    public var sessionId: String
    public var project: String
    public var cwd: String
    public var kind: RequestKind
    public var title: String            // p. ej. "Ejecutar comando"
    public var toolName: String?
    public var summary: String          // una línea, legible a distancia
    public var fullAction: String       // acción completa (se muestra antes de confirmar)
    public var createdAt: Double
    public var status: RequestStatus
    /// true solo si hay un hook bloqueante esperando la decisión (interfaz oficial PermissionRequest).
    public var canDecideFromDock: Bool
    /// Destino al tocar: deep link verificado o solo abrir la app.
    public var openTarget: OpenTarget
    public var questions: [QuestionSpec]? = nil
    /// true si la acción es demasiado larga y se muestra recortada: se puede decidir, pero con aviso.
    public var partial: Bool? = nil
    /// Por qué no se puede decidir desde el dock: noHook | off | codexBusy | expired | closed. nil si sí se puede.
    public var why: String? = nil
    public var safeSummary: String? = nil   // resumen para el historial, con secretos ocultos ANTES de recortar
    public init(id: String, agent: AgentKind, sessionKey: String, sessionId: String, project: String, cwd: String, kind: RequestKind, title: String, toolName: String?, summary: String, fullAction: String, createdAt: Double, status: RequestStatus, canDecideFromDock: Bool, openTarget: OpenTarget) {
        self.id = id; self.agent = agent; self.sessionKey = sessionKey; self.sessionId = sessionId; self.project = project; self.cwd = cwd
        self.kind = kind; self.title = title; self.toolName = toolName; self.summary = summary; self.fullAction = fullAction
        self.createdAt = createdAt; self.status = status; self.canDecideFromDock = canDecideFromDock; self.openTarget = openTarget
    }
}

public struct QuestionOption: Codable, Equatable {
    public var label: String
    public var description: String
    public init(label: String, description: String) { self.label = label; self.description = description }
}

public struct QuestionSpec: Codable, Equatable {
    public var question: String
    public var header: String
    public var multiSelect: Bool
    public var options: [QuestionOption]
    public init(question: String, header: String, multiSelect: Bool, options: [QuestionOption]) {
        self.question = question; self.header = header; self.multiSelect = multiSelect; self.options = options
    }

    /// Interpreta el tool_input de AskUserQuestion. Devuelve nil si la forma no es la esperada.
    public static func parse(_ input: Any?) -> [QuestionSpec]? {
        guard let d = input as? [String: Any], let qs = d["questions"] as? [[String: Any]], !qs.isEmpty, qs.count <= 4 else { return nil }
        var out: [QuestionSpec] = []
        for q in qs {
            guard let text = q["question"] as? String, !text.isEmpty else { return nil }
            let opts = (q["options"] as? [[String: Any]] ?? []).compactMap { o -> QuestionOption? in
                guard let l = o["label"] as? String else { return nil }
                return QuestionOption(label: l, description: o["description"] as? String ?? "")
            }
            out.append(QuestionSpec(question: text, header: q["header"] as? String ?? "", multiSelect: q["multiSelect"] as? Bool ?? false, options: opts))
        }
        return out
    }

    /// Valida respuestas por posición: una por pregunta, no vacías y acotadas.
    public static func validAnswers(_ answers: [String], count: Int) -> Bool {
        answers.count == count && answers.allSatisfy { !$0.trimmingCharacters(in: .whitespacesAndNewlines).isEmpty && $0.count <= 1000 }
    }
}

public struct OpenTarget: Codable, Equatable {
    /// "exact" = abre la conversación/solicitud exacta (verificado); "app" = solo abre la app.
    public var precision: String
    public var label: String            // "Abrir solicitud" | "Abrir Claude" | "Abrir Codex"
    public init(precision: String, label: String) { self.precision = precision; self.label = label }
}

public struct MacMetrics: Codable, Equatable {
    public var readAt: Double
    public var batteryPercent: Int?
    public var charging: Bool?
    public var onAC: Bool?
    public var cpuPercent: Double
    public var memoryPressure: String   // normal | warning | critical
    public var memoryUsedPercent: Double
    public var thermal: String          // nominal | fair | serious | critical
    public var uptimeSec: Double
    public init(readAt: Double, batteryPercent: Int?, charging: Bool?, onAC: Bool?, cpuPercent: Double, memoryPressure: String, memoryUsedPercent: Double, thermal: String, uptimeSec: Double) {
        self.readAt = readAt; self.batteryPercent = batteryPercent; self.charging = charging; self.onAC = onAC
        self.cpuPercent = cpuPercent; self.memoryPressure = memoryPressure; self.memoryUsedPercent = memoryUsedPercent
        self.thermal = thermal; self.uptimeSec = uptimeSec
    }
}

public struct ProcessUsage: Codable, Equatable {
    public var name: String
    public var cpuPercent: Double
    public var memoryMB: Double
    public init(name: String, cpuPercent: Double, memoryMB: Double) { self.name = name; self.cpuPercent = cpuPercent; self.memoryMB = memoryMB }
}

public struct MediaState: Codable, Equatable {
    public var source: String           // "Música" | "Spotify"
    public var playing: Bool
    public var title: String
    public var artist: String
    public var canControl: Bool
    public var readAt: Double
    public init(source: String, playing: Bool, title: String, artist: String, canControl: Bool, readAt: Double) {
        self.source = source; self.playing = playing; self.title = title; self.artist = artist; self.canControl = canControl; self.readAt = readAt
    }
}

public enum TimerRunState: String, Codable { case running, paused, finished, cancelled }

public struct DockTimer: Codable, Equatable {
    public var id: String
    public var label: String
    public var durationSec: Double
    public var state: TimerRunState
    /// Hora de vencimiento absoluta (epoch) mientras corre; permite recuperar tras reposo/reinicio.
    public var endsAt: Double?
    public var remainingSec: Double     // vigente cuando está en pausa
    public var alertOn: String          // "dock" | "mac" | "both"
    public var origin: String           // "dock" | "mac" | "siri"
    public var updatedAt: Double
    /// Solo en ciclos Pomodoro.
    public var phase: String? = nil          // focus | break
    public var cycle: Int? = nil
    public var cycles: Int? = nil
    public init(id: String, label: String, durationSec: Double, state: TimerRunState, endsAt: Double?, remainingSec: Double, alertOn: String, origin: String, updatedAt: Double) {
        self.id = id; self.label = label; self.durationSec = durationSec; self.state = state; self.endsAt = endsAt
        self.remainingSec = remainingSec; self.alertOn = alertOn; self.origin = origin; self.updatedAt = updatedAt
    }
}

public struct Integration: Codable, Equatable {
    public var id: String               // claude | codex | metrics | music | spotify | browser | timer | shortcuts
    public var name: String
    public var status: String           // connected | needsSetup | unavailable | denied
    public var note: String
    public init(id: String, name: String, status: String, note: String) { self.id = id; self.name = name; self.status = status; self.note = note }
}

public struct SystemInfo: Codable, Equatable {
    public var cores: [Double] = []          // % por núcleo lógico
    public var cpuHistory: [Double] = []     // últimas 60 lecturas
    public var netHistory: [Double] = []     // descarga, bytes/s, mismas lecturas
    public var netDownBps: Double = 0
    public var netUpBps: Double = 0
    public var diskFreeGB: Double?
    public var diskTotalGB: Double?
    public var memAppGB: Double = 0
    public var memWiredGB: Double = 0
    public var memCompressedGB: Double = 0
    public var memTotalGB: Double = 0
    public var batteryHealthPercent: Int?
    public var batteryCycles: Int?
    public init() {}
}

public struct ControlState: Codable, Equatable {
    public var volume: Int?
    public var outputMuted: Bool?
    public var micMuted: Bool?
    public var mediaKeysAllowed: Bool
    public init(volume: Int?, outputMuted: Bool?, micMuted: Bool?, mediaKeysAllowed: Bool) {
        self.volume = volume; self.outputMuted = outputMuted; self.micMuted = micMuted; self.mediaKeysAllowed = mediaKeysAllowed
    }
}

/// Botón de la página «Mandos». Se define solo en el Mac; el teléfono únicamente envía su id.
public struct DockAction: Codable, Equatable {
    public var id: String
    public var kind: String      // mic | mute | lock | app | shortcut
    public var title: String
    public var active: Bool?
    public init(id: String, kind: String, title: String, active: Bool? = nil) { self.id = id; self.kind = kind; self.title = title; self.active = active }
}

public struct AgendaEvent: Codable, Equatable {
    public var title: String
    public var calendar: String
    public var start: Double
    public var end: Double
    public var joinable: Bool? = nil    // hay un enlace de videollamada conocido; el enlace no sale del Mac
    public init(title: String, calendar: String, start: Double, end: Double) { self.title = title; self.calendar = calendar; self.start = start; self.end = end }
}

public struct Agenda: Codable, Equatable {
    public var status: String        // off | connected | denied
    public var next: AgendaEvent?
    public init(status: String, next: AgendaEvent?) { self.status = status; self.next = next }
}

public struct ProjectStat: Codable, Equatable {
    public var project: String
    public var agent: AgentKind
    public var workingSec: Double
    public var waitingSec: Double
    public init(project: String, agent: AgentKind, workingSec: Double, waitingSec: Double) { self.project = project; self.agent = agent; self.workingSec = workingSec; self.waitingSec = waitingSec }
}

public struct DayStats: Codable, Equatable {
    public var day: String                   // yyyy-MM-dd (hora local del Mac)
    public var approved: Int = 0             // aprobadas desde el dock
    public var denied: Int = 0               // rechazadas desde el dock
    public var elsewhere: Int = 0            // permisos resueltos en la app oficial
    public var focusMinutes: Double = 0
    public var focusSessions: Int = 0
    public var projects: [ProjectStat] = []
    public init(day: String) { self.day = day }
}

public struct RunningApp: Codable, Equatable {
    public var pid: Int
    public var key: String          // bundle id
    public var name: String
    public var active: Bool
    public var hidden: Bool
    public var minimized: Bool
    public var canQuit: Bool
    public var icon: String?        // PNG 72 px en base64; solo la primera vez
    public init(pid: Int, key: String, name: String, active: Bool, hidden: Bool, minimized: Bool, canQuit: Bool, icon: String?) {
        self.pid = pid; self.key = key; self.name = name; self.active = active; self.hidden = hidden; self.minimized = minimized; self.canQuit = canQuit; self.icon = icon
    }
}

public struct RemoteState: Codable, Equatable {
    public var enabled: Bool
    public var expiresAt: Double?
    public var allowed: Bool        // permiso de Accesibilidad
    public init(enabled: Bool, expiresAt: Double?, allowed: Bool) { self.enabled = enabled; self.expiresAt = expiresAt; self.allowed = allowed }
}

public struct MacNotice: Codable, Equatable {
    public var id: String
    public var app: String
    public var title: String
    public var body: String
    public var at: Double
    public init(id: String, app: String, title: String, body: String, at: Double) { self.id = id; self.app = app; self.title = title; self.body = body; self.at = at }
}

public struct LaunchableApp: Codable, Equatable {
    public var key: String
    public var name: String
    public var running: Bool
    public var icon: String?
    public init(key: String, name: String, running: Bool, icon: String?) { self.key = key; self.name = name; self.running = running; self.icon = icon }
}

public struct NowPlaying: Codable, Equatable {
    public var app: String
    public var title: String?
    public var playing: Bool
    public init(app: String, title: String?, playing: Bool) { self.app = app; self.title = title; self.playing = playing }
}

/// Instantánea completa que el Mac envía al teléfono en cada cambio (pocos KB).
public struct DockSnapshot: Codable {
    public var seq: Int
    public var serverTime: Double
    public var macName: String
    public var macState: String         // awake | goingToSleep
    public var agents: [AgentSession]
    public var requests: [PendingRequest]
    public var metrics: MacMetrics?
    public var media: MediaState?
    public var timers: [DockTimer]
    public var integrations: [Integration]
    public var system: SystemInfo? = nil
    public var controls: ControlState? = nil
    public var actions: [DockAction]? = nil
    public var agenda: Agenda? = nil
    public var stats: [DayStats]? = nil      // hasta 7 días, el último es hoy
    public var remote: RemoteState? = nil
    public var notices: [MacNotice]? = nil
    public var noticesStatus: String? = nil  // off | on | denied
    public var nowPlaying: NowPlaying? = nil
    public var usage: [ProviderUsage]? = nil
    public var keepAwake: Bool? = nil
    public var lowPower: Bool? = nil         // ahorro de batería del Mac
    public var trustUntil: Double? = nil     // vencimiento del permiso de este teléfono
    public var skips: [SkipAction]? = nil
    public var allowBypass: Bool? = nil
    public var context: ContextState? = nil
    public var helperVersion: String? = nil
    public init(seq: Int, serverTime: Double, macName: String, macState: String, agents: [AgentSession], requests: [PendingRequest], metrics: MacMetrics?, media: MediaState?, timers: [DockTimer], integrations: [Integration]) {
        self.seq = seq; self.serverTime = serverTime; self.macName = macName; self.macState = macState; self.agents = agents
        self.requests = requests; self.metrics = metrics; self.media = media; self.timers = timers; self.integrations = integrations
    }
}

/// Mensajes del teléfono al Mac. Solo comandos tipados de una lista cerrada: no existe
/// ninguna ruta que ejecute texto arbitrario enviado por el teléfono.
public struct ClientCommand: Codable {
    public var type: String             // snapshot | decision | open | timer | media | processes | ping
    public var requestId: String?
    public var decision: String?        // allow | deny
    public var timerAction: String?     // start | pause | resume | cancel
    public var timerId: String?
    public var minutes: Double?
    public var label: String?
    public var alertOn: String?
    public var mediaAction: String?     // playpause (reproductor con título) | key
    public var key: String?             // playpause | next | prev | volup | voldown | mute
    public var level: Int?              // volumen del Mac 0–100
    public var actionId: String?
    public var op: String?              // control remoto y apps: lista cerrada
    public var dx: Double?
    public var dy: Double?
    public var mods: [String]?
    public var text: String?
    public var pid: Int?
    public var appKey: String?
    public var known: [String]?         // iconos que el teléfono ya tiene
    public var answers: [String]?       // respuestas por posición a AskUserQuestion
    public var mode: String?            // modo a aplicar al aprobar (solo Claude)
    public var agent: String?           // claude | codex (controles de sesión)
    public var appVersion: String?      // versión de la app del teléfono
    public var lang: String?            // idioma activo en el teléfono
    public init(type: String) { self.type = type }
}

public struct ServerMessage: Codable {
    public var type: String             // snapshot | processes | ack | error | sleeping
    public var snapshot: DockSnapshot?
    public var processes: [ProcessUsage]?
    public var ok: Bool?
    public var message: String?
    public var requestId: String?
    public var apps: [RunningApp]?
    public var installed: [LaunchableApp]?
    public var history: [DecisionRecord]?
    public init(type: String) { self.type = type }
}

public enum Wire {
    public static let serviceType = "_ncidock._tcp"
    public static let defaultPort: UInt16 = 47_420
    public static let maxFrame = 512 * 1024

    public static let encoder: JSONEncoder = { let e = JSONEncoder(); e.outputFormatting = [.sortedKeys]; return e }()
    public static let decoder = JSONDecoder()
}

public extension String {
    func truncated(_ n: Int) -> String { count <= n ? self : String(prefix(n - 1)) + "…" }
}
