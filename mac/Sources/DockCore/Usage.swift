import Foundation

public struct UsageWindow: Codable, Equatable {
    public var label: String            // «5 horas», «Semanal», «Semanal · <modelo>»
    public var usedPercent: Double
    public var resetsAt: Double?        // epoch; nil si no se pudo interpretar
    public init(label: String, usedPercent: Double, resetsAt: Double?) { self.label = label; self.usedPercent = usedPercent; self.resetsAt = resetsAt }
}

public struct ProviderUsage: Codable, Equatable {
    public var provider: String         // claude | codex
    public var windows: [UsageWindow]
    public var readAt: Double
    public var plan: String?
    public var error: String?
    public init(provider: String, windows: [UsageWindow], readAt: Double, plan: String? = nil, error: String? = nil) {
        self.provider = provider; self.windows = windows; self.readAt = readAt; self.plan = plan; self.error = error
    }
}

/// Modos de permiso que `decision.updatedPermissions` admite (documentación de hooks de Claude Code).
public enum ClaudeModes {
    public static let all = ["default", "acceptEdits", "plan", "auto", "bypassPermissions"]
    public static func isAllowed(_ mode: String, bypassEnabled: Bool) -> Bool {
        all.contains(mode) && (mode != "bypassPermissions" || bypassEnabled)
    }
}

public enum UsageParser {
    /// Interpreta el texto de `/usage` de Claude Code («Current session: 5% used · resets Dec 1 at 3:49am (America/Panama)»).
    public static func claude(_ text: String, now: Date = Date()) -> [UsageWindow] {
        let pattern = #"^Current (session|week \(([^)]+)\)): (\d+(?:\.\d+)?)% used(?: · resets (.+?)(?: \(([^)]+)\))?)?\s*$"#
        guard let re = try? NSRegularExpression(pattern: pattern) else { return [] }
        var out: [UsageWindow] = []
        for line in text.split(separator: "\n").map(String.init) {
            guard let m = re.firstMatch(in: line, range: NSRange(line.startIndex..., in: line)) else { continue }
            func g(_ i: Int) -> String? { Range(m.range(at: i), in: line).map { String(line[$0]) } }
            guard let pct = g(3).flatMap(Double.init) else { continue }
            let label: String
            if g(1) == "session" { label = "5 horas" }
            else if g(2) == "all models" { label = trMark("Semanal") }
            else { label = I18n.format(trMark("Semanal · {0}"), [g(2) ?? ""]) }
            out.append(UsageWindow(label: label, usedPercent: pct, resetsAt: g(4).flatMap { date($0, zone: g(5), now: now) }))
        }
        return out
    }

    /// «Dec 1 at 3:49am», «Dec 6 at 12am» o «3:49am». El año no viene: se toma el próximo futuro.
    static func date(_ s: String, zone: String?, now: Date) -> Double? {
        let tz = zone.flatMap(TimeZone.init(identifier:)) ?? .current
        var cal = Calendar(identifier: .gregorian); cal.timeZone = tz
        let f = DateFormatter(); f.locale = Locale(identifier: "en_US_POSIX"); f.timeZone = tz; f.calendar = cal
        let year = cal.component(.year, from: now)
        for format in ["MMM d 'at' h:mma yyyy", "MMM d 'at' ha yyyy", "MMM d, h:mma yyyy", "MMM d, ha yyyy"] {
            f.dateFormat = format
            if let d = f.date(from: "\(s) \(year)") {
                // Un reinicio de enero leído en diciembre pertenece al año siguiente.
                if d < now.addingTimeInterval(-2 * 86_400), let next = f.date(from: "\(s) \(year + 1)") { return next.timeIntervalSince1970 }
                return d.timeIntervalSince1970
            }
        }
        for format in ["h:mma", "ha"] {
            f.dateFormat = format
            if let t = f.date(from: s) {
                let c = cal.dateComponents([.hour, .minute], from: t)
                guard var d = cal.date(bySettingHour: c.hour ?? 0, minute: c.minute ?? 0, second: 0, of: now) else { return nil }
                if d < now { d = d.addingTimeInterval(86_400) }
                return d.timeIntervalSince1970
            }
        }
        return nil
    }

    /// Respuesta de `account/rateLimits/read`. La ventana se identifica por su duración, no por su posición.
    public static func codex(_ result: [String: Any]) -> [UsageWindow] {
        guard let limits = result["rateLimits"] as? [String: Any] else { return [] }
        var out: [UsageWindow] = []
        for key in ["primary", "secondary"] {
            guard let w = limits[key] as? [String: Any], let used = (w["usedPercent"] as? NSNumber)?.doubleValue else { continue }
            let mins = (w["windowDurationMins"] as? NSNumber)?.intValue ?? 0
            let label: String
            switch mins {
            case 300: label = "5 horas"
            case 10_080: label = trMark("Semanal")
            case let m where m >= 1440: label = I18n.format(trMark("{0} días"), [m / 1440])
            case let m where m >= 60: label = I18n.format(trMark("{0} horas"), [m / 60])
            default: label = trMark("Ventana")
            }
            out.append(UsageWindow(label: label, usedPercent: used, resetsAt: (w["resetsAt"] as? NSNumber)?.doubleValue))
        }
        return out
    }
}
