import Foundation
import AppKit
import ApplicationServices
import CryptoKit
import DockCore

/// EXPERIMENTAL y no oficial: macOS no ofrece una API para leer avisos de otras apps. Se leen, mediante
/// Accesibilidad, los avisos emergentes mientras están en pantalla. No ve avisos silenciados (modo Concentración)
/// ni el historial, y una actualización de macOS puede cambiar la estructura. Solo se guardan en memoria.
final class MacNotices {
    static let shared = MacNotices()
    private var timer: Timer?
    private(set) var items: [MacNotice] = []
    private var seen: [String: Double] = [:]
    private(set) var capturedCount = 0

    var status: String {
        if !Prefs.macNotices { return "off" }
        return AXIsProcessTrusted() ? "on" : "denied"
    }

    func start() {
        timer?.invalidate(); timer = nil
        guard Prefs.macNotices else { items = []; return }
        timer = Timer.scheduledTimer(withTimeInterval: 1.2, repeats: true) { [weak self] _ in self?.poll() }
        timer?.tolerance = 0.3
    }

    func clear() { items = []; DockStore.shared.changed() }

    /// Solo quita la copia del dock: el Centro de notificaciones del Mac no se toca.
    func remove(_ id: String) {
        items.removeAll { $0.id == id }
        DockStore.shared.changed()
    }

    private func attr(_ e: AXUIElement, _ name: String) -> CFTypeRef? {
        var v: CFTypeRef?
        return AXUIElementCopyAttributeValue(e, name as CFString, &v) == .success ? v : nil
    }

    private func poll() {
        guard AXIsProcessTrusted(),
              let nc = NSRunningApplication.runningApplications(withBundleIdentifier: "com.apple.notificationcenterui").first else { return }
        let app = AXUIElementCreateApplication(nc.processIdentifier)
        AXUIElementSetMessagingTimeout(app, 0.3)
        guard let windows = attr(app, kAXWindowsAttribute) as? [AXUIElement], !windows.isEmpty else { return }
        var budget = 250
        for w in windows { walk(w, depth: 0, budget: &budget) }
    }

    /// Cada aviso es un grupo con subrol de banner o alerta; sus textos son título y cuerpo.
    private func walk(_ e: AXUIElement, depth: Int, budget: inout Int) {
        guard budget > 0, depth < 12 else { return }
        budget -= 1
        let subrole = attr(e, kAXSubroleAttribute) as? String ?? ""
        if subrole.hasPrefix("AXNotificationCenterBanner") || subrole.hasPrefix("AXNotificationCenterAlert") {
            var texts: [String] = []
            collect(e, into: &texts, depth: 0)
            let description = attr(e, kAXDescriptionAttribute) as? String ?? ""
            add(texts: texts, description: description)
            return
        }
        for c in attr(e, kAXChildrenAttribute) as? [AXUIElement] ?? [] { walk(c, depth: depth + 1, budget: &budget) }
    }

    private func collect(_ e: AXUIElement, into out: inout [String], depth: Int) {
        guard depth < 8, out.count < 8 else { return }
        if (attr(e, kAXRoleAttribute) as? String) == kAXStaticTextRole, let v = attr(e, kAXValueAttribute) as? String, !v.isEmpty { out.append(v) }
        for c in attr(e, kAXChildrenAttribute) as? [AXUIElement] ?? [] { collect(c, into: &out, depth: depth + 1) }
    }

    private func add(texts: [String], description: String) {
        let title = texts.first ?? description
        guard !title.isEmpty else { return }
        let body = texts.dropFirst().joined(separator: " · ")
        // La descripción accesible suele empezar por el nombre de la app: «App, Título, Cuerpo».
        var source = ""
        if let comma = description.firstIndex(of: ","), !texts.isEmpty {
            let head = String(description[..<comma])
            if head != title { source = head }
        }
        let key = DockCrypto.sha256(Data((source + title + body).utf8)).prefix(8).map { String(format: "%02x", $0) }.joined()
        let t = now()
        seen = seen.filter { t - $0.value < 90 }
        if seen[key] != nil { seen[key] = t; return }
        seen[key] = t
        capturedCount += 1
        items.insert(MacNotice(id: "\(key)-\(Int(t))", app: source.truncated(40), title: title.truncated(100), body: body.truncated(240), at: t), at: 0)
        if items.count > 15 { items.removeLast(items.count - 15) }
        Log.info("mac notice captured") // nunca se registra el contenido
        DockStore.shared.changed()
    }
}
