import Foundation
import DockCore

/// Instala y retira los hooks de NCI Dock de forma reversible:
///  - Copia de seguridad fechada antes de cada escritura.
///  - Combina con los hooks existentes; nunca sobrescribe ni reordena los ajenos.
///  - Solo toca entradas cuyo comando contiene «ncidock-hook».
enum HookInstaller {
    static let marker = "ncidock-hook"
    static var hookBinary: String {
        Bundle.main.bundleURL.appendingPathComponent("Contents/MacOS/ncidock-hook").path
    }
    static var claudeSettings: URL { FileManager.default.homeDirectoryForCurrentUser.appendingPathComponent(".claude/settings.json") }
    static var codexHooks: URL {
        let home = ProcessInfo.processInfo.environment["CODEX_HOME"].map { URL(fileURLWithPath: $0) }
            ?? FileManager.default.homeDirectoryForCurrentUser.appendingPathComponent(".codex")
        return home.appendingPathComponent("hooks.json")
    }

    static let claudeEvents = ["SessionStart", "SessionEnd", "UserPromptSubmit", "PreToolUse", "PostToolUse",
                               "PostToolUseFailure", "PermissionRequest", "PermissionDenied", "Notification", "Stop"]
    static let codexEvents = ["SessionStart", "SessionEnd", "UserPromptSubmit", "PreToolUse", "PostToolUse",
                              "PermissionRequest", "Stop", "Interrupt"]

    static func command(_ agent: String) -> String { "'\(hookBinary.replacingOccurrences(of: "'", with: "'\\''"))' \(agent)" }

    struct Status { var claude: Bool; var codex: Bool }

    static func status() -> Status {
        Status(claude: contains(claudeSettings), codex: contains(codexHooks))
    }

    /// Mira los manejadores de verdad: el texto suelto también aparece en la descripción que deja la instalación.
    private static func contains(_ url: URL) -> Bool {
        guard let root = try? load(url), let hooks = root["hooks"] as? [String: Any] else { return false }
        return hooks.values.contains { v in
            (v as? [[String: Any]] ?? []).contains { g in
                (g["hooks"] as? [[String: Any]] ?? []).contains { ($0["command"] as? String ?? "").contains(marker) }
            }
        }
    }

    enum InstallError: Error, LocalizedError {
        case unreadable(String)
        var errorDescription: String? { if case .unreadable(let p) = self { return tr("No se pudo interpretar {0}; no se modificó.", p) }; return nil }
    }

    // MARK: Claude Code (~/.claude/settings.json)

    static func installClaude() throws {
        var root = try load(claudeSettings)
        try backup(claudeSettings)
        var hooks = root["hooks"] as? [String: Any] ?? [:]
        for ev in claudeEvents {
            var groups = stripOurs(hooks[ev] as? [[String: Any]] ?? [])
            let timeout = ev == "PermissionRequest" ? 595 : 5
            groups.append(["hooks": [["type": "command", "command": command("claude"), "timeout": timeout]]])
            hooks[ev] = groups
        }
        root["hooks"] = hooks
        try write(root, to: claudeSettings)
        Log.info("claude hooks installed")
    }

    static func uninstallClaude() throws {
        guard FileManager.default.fileExists(atPath: claudeSettings.path) else { return }
        var root = try load(claudeSettings)
        try backup(claudeSettings)
        if var hooks = root["hooks"] as? [String: Any] {
            for (ev, v) in hooks {
                let g = stripOurs(v as? [[String: Any]] ?? [])
                if g.isEmpty { hooks.removeValue(forKey: ev) } else { hooks[ev] = g }
            }
            if hooks.isEmpty { root.removeValue(forKey: "hooks") } else { root["hooks"] = hooks }
        }
        try write(root, to: claudeSettings)
        Log.info("claude hooks removed")
    }

    // MARK: Codex (~/.codex/hooks.json)

    static func installCodex() throws {
        var root = try load(codexHooks)
        try backup(codexHooks)
        var hooks = root["hooks"] as? [String: Any] ?? [:]
        for ev in codexEvents {
            var groups = stripOurs(hooks[ev] as? [[String: Any]] ?? [])
            var h: [String: Any] = ["type": "command", "command": command("codex")]
            if ev == "PermissionRequest" { h["timeout"] = 595 }
            else { h["async"] = true; h["timeout"] = ev == "SessionEnd" || ev == "Interrupt" ? 1 : 5 }
            groups.append(["hooks": [h]])
            hooks[ev] = groups
        }
        root["hooks"] = hooks
        if root["description"] == nil { root["description"] = "Hooks de usuario. Las entradas con ncidock-hook las gestiona NCI Dock." }
        try write(root, to: codexHooks)
        Log.info("codex hooks installed")
    }

    static func uninstallCodex() throws {
        guard FileManager.default.fileExists(atPath: codexHooks.path) else { return }
        var root = try load(codexHooks)
        try backup(codexHooks)
        if var hooks = root["hooks"] as? [String: Any] {
            for (ev, v) in hooks {
                let g = stripOurs(v as? [[String: Any]] ?? [])
                if g.isEmpty { hooks.removeValue(forKey: ev) } else { hooks[ev] = g }
            }
            root["hooks"] = hooks
        }
        if root["description"] as? String == "Hooks de usuario. Las entradas con ncidock-hook las gestiona NCI Dock." { root.removeValue(forKey: "description") }
        try write(root, to: codexHooks)
        Log.info("codex hooks removed")
    }

    // MARK: utilidades

    /// Quita de cada grupo los manejadores de NCI Dock; elimina grupos que queden vacíos.
    static func stripOurs(_ groups: [[String: Any]]) -> [[String: Any]] {
        groups.compactMap { g in
            var g = g
            let hs = (g["hooks"] as? [[String: Any]] ?? []).filter { !(($0["command"] as? String ?? "").contains(marker)) }
            if hs.isEmpty && g["hooks"] != nil { return nil }
            g["hooks"] = hs
            return g
        }
    }

    static func load(_ url: URL) throws -> [String: Any] {
        guard FileManager.default.fileExists(atPath: url.path) else { return [:] }
        let d = try Data(contentsOf: url)
        if d.isEmpty { return [:] }
        guard let o = try? JSONSerialization.jsonObject(with: d) as? [String: Any] else { throw InstallError.unreadable(url.path) }
        return o
    }

    static func backup(_ url: URL) throws {
        guard FileManager.default.fileExists(atPath: url.path) else { return }
        let dir = HookIPC.supportDir.appendingPathComponent("backups", isDirectory: true)
        try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true, attributes: [.posixPermissions: 0o700])
        let f = DateFormatter(); f.dateFormat = "yyyyMMdd-HHmmss"
        let name = "\(f.string(from: Date()))-\(url.deletingLastPathComponent().lastPathComponent)-\(url.lastPathComponent)"
        let dest = dir.appendingPathComponent(name)
        try FileManager.default.copyItem(at: url, to: dest)
        chmod(dest.path, 0o600)   // puede contener claves en `env`
        chmod(dir.path, 0o700)
        // Conserva solo las 20 más recientes.
        if let all = try? FileManager.default.contentsOfDirectory(atPath: dir.path).sorted(), all.count > 20 {
            for old in all.prefix(all.count - 20) { try? FileManager.default.removeItem(at: dir.appendingPathComponent(old)) }
        }
    }

    static func write(_ o: [String: Any], to url: URL) throws {
        try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
        let d = try JSONSerialization.data(withJSONObject: o, options: [.prettyPrinted, .sortedKeys, .withoutEscapingSlashes])
        let attrs = try? FileManager.default.attributesOfItem(atPath: url.path)
        try d.write(to: url, options: .atomic)
        if let perm = attrs?[.posixPermissions] as? NSNumber { chmod(url.path, mode_t(perm.uint16Value)) }
    }
}
