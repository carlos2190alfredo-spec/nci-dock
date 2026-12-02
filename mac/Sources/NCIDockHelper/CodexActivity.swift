import Foundation
import DockCore

/// Consulta cada pocos segundos el catálogo de ChatGPT. Se usa solo desde la cola principal.
final class CodexActivity {
    static let shared = CodexActivity()

    private var entries: [CodexCatalog.Entry] = []
    private var dismissed: [String: Double] = [:]
    private let queue = DispatchQueue(label: "nci.codex.catalog", qos: .utility)
    private var timer: Timer?
    private var reading = false
    private var unreadable = false

    func start() {
        timer = Timer.scheduledTimer(withTimeInterval: 3, repeats: true) { [weak self] _ in self?.refresh() }
        refresh()
    }

    func refresh() {
        guard Prefs.codexActivity else { apply([]); return }
        let path = CodexCatalog.defaultPath
        guard !reading, FileManager.default.fileExists(atPath: path) else { return }
        reading = true
        let titles = Prefs.codexTitles
        queue.async { [weak self] in
            let found = CodexCatalog.recent(path: path, since: Date().timeIntervalSince1970 - CodexCatalog.window, includeTitles: titles)
            DispatchQueue.main.async {
                guard let self else { return }
                self.reading = false
                guard Prefs.codexActivity, titles == Prefs.codexTitles else { return }
                if let found { self.unreadable = false; self.apply(found) }
                else if !self.unreadable { self.unreadable = true; Log.info("codex catalog unreadable") }
            }
        }
    }

    private func apply(_ new: [CodexCatalog.Entry]) {
        // También cambia lo visible cuando una entrada envejece y sale de la ventana.
        let fresh = new.filter { Date().timeIntervalSince1970 - $0.updatedAt <= CodexCatalog.window }
        guard fresh != entries else { return }
        if fresh.count != entries.count { Log.info("codex catalog recent=\(fresh.count)") }
        entries = fresh
        DockStore.shared.changed()
    }

    func sessions(hooked: Set<String>) -> [AgentSession] {
        CodexCatalog.sessions(entries, hooked: hooked, dismissed: dismissed, untitled: trd("Conversación"),
                              noProject: trMark("Sin proyecto"), detail: trd("Sin estado en vivo"))
    }

    /// Quita la tarjeta del dock (no borra nada en ChatGPT). Devuelve false si la clave no es de esta lista.
    func dismiss(_ key: String) -> Bool {
        guard let s = sessions(hooked: []).first(where: { $0.key == key }) else { return false }
        dismissed[key] = s.lastActivity
        DockStore.shared.changed()
        return true
    }
}
