import Foundation
import SQLite3

/// Actividad reciente de ChatGPT y Codex según el catálogo local de la app ChatGPT
/// (`~/.codex/sqlite/codex.db`). No es una interfaz oficial: puede cambiar con una actualización, y en ese
/// caso la lectura simplemente no devuelve nada. Se abre en solo lectura y no se leen mensajes.
/// El catálogo dice cuándo cambió una conversación, no si sigue trabajando.
public enum CodexCatalog {
    public struct Entry: Equatable {
        public var id: String
        public var cloud: Bool          // conversación de ChatGPT en la nube (no un hilo local de Codex)
        public var updatedAt: Double    // epoch segundos
        public var cwd: String
        public var title: String?       // solo si se pidió expresamente
        public init(id: String, cloud: Bool, updatedAt: Double, cwd: String, title: String? = nil) {
            self.id = id; self.cloud = cloud; self.updatedAt = updatedAt; self.cwd = cwd; self.title = title
        }
    }

    public static var defaultPath: String { NSHomeDirectory() + "/.codex/sqlite/codex.db" }

    /// Cuánto tiempo se muestra una conversación desde su último cambio.
    public static let window: Double = 3 * 3600

    /// Devuelve nil si no se puede leer (no existe, está ocupada o cambió su formato).
    public static func recent(path: String, since: Double, limit: Int = 6, includeTitles: Bool) -> [Entry]? {
        var db: OpaquePointer?
        defer { sqlite3_close(db) }
        guard sqlite3_open_v2(path, &db, SQLITE_OPEN_READONLY, nil) == SQLITE_OK else { return nil }
        sqlite3_busy_timeout(db, 200)
        // Sin permiso para mostrar títulos, la consulta ni siquiera los pide.
        let title = includeTitles ? "display_title" : "NULL"
        // Las marcas de tiempo pueden venir en segundos o en milisegundos.
        let seconds = "(CASE WHEN source_updated_at > 100000000000 THEN source_updated_at / 1000.0 ELSE source_updated_at END)"
        let sql = """
        SELECT thread_id, host_id, \(seconds), IFNULL(cwd, ''), \(title) FROM local_thread_catalog
        WHERE missing_candidate = 0 AND \(seconds) >= ?1
          AND IFNULL(thread_source, '') NOT LIKE '%subagent%' AND source_kind NOT LIKE '%subagent%'
        ORDER BY 3 DESC LIMIT ?2
        """
        var st: OpaquePointer?
        defer { sqlite3_finalize(st) }
        guard sqlite3_prepare_v2(db, sql, -1, &st, nil) == SQLITE_OK else { return nil }
        sqlite3_bind_double(st, 1, since)
        sqlite3_bind_int(st, 2, Int32(limit))
        func text(_ i: Int32) -> String? { sqlite3_column_text(st, i).map { String(cString: $0) } }
        var out: [Entry] = []
        while true {
            switch sqlite3_step(st) {
            case SQLITE_ROW:
                guard let id = text(0), let host = text(1), !id.isEmpty else { continue }
                out.append(Entry(id: id, cloud: host.hasPrefix("chatgpt:"), updatedAt: sqlite3_column_double(st, 2), cwd: text(3) ?? "",
                                 title: text(4).map { String($0.replacingOccurrences(of: "\n", with: " ").prefix(60)) }))
            case SQLITE_DONE: return out
            default: return nil
            }
        }
    }

    /// Convierte las entradas en tarjetas del panel. Las que ya llegan por hooks (estado en vivo) se omiten,
    /// y una quitada a mano solo vuelve si cambia después.
    public static func sessions(_ entries: [Entry], hooked: Set<String>, dismissed: [String: Double],
                                untitled: String, noProject: String, detail: String) -> [AgentSession] {
        entries.compactMap { e in
            let agent: AgentKind = e.cloud ? .chatgpt : .codex
            let key = "\(agent.rawValue):\(e.id)"
            if hooked.contains(key) { return nil }
            if let at = dismissed[key], e.updatedAt <= at + 1 { return nil }
            let folder = e.cwd.isEmpty ? "" : (e.cwd as NSString).lastPathComponent
            let name = e.title.flatMap { $0.isEmpty ? nil : $0 } ?? (e.cloud ? untitled : (folder.isEmpty ? noProject : folder))
            var s = AgentSession(key: key, agent: agent, sessionId: e.id, project: name, cwd: e.cwd, state: .recent,
                                 lastActivity: e.updatedAt, lastEvent: "catalog", source: "catalog", detail: detail)
            s.surface = "desktop"
            return s
        }
    }
}
