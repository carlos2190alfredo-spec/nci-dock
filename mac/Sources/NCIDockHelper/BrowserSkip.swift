import Foundation
import AppKit
import ApplicationServices
import DockCore

/// Botones «Saltar anuncio / intro / resumen» de la página que está sonando en el navegador. Se leen por
/// Accesibilidad y SOLO se pulsan cuando la persona toca el botón en el dock: nunca de forma automática.
final class BrowserSkip {
    static let shared = BrowserSkip()
    private(set) var available: [SkipAction] = []
    private let queue = DispatchQueue(label: "ncidock.skip", qos: .utility)
    private var scanning = false
    private var nextScanAt = 0.0
    private var enhanced = Set<pid_t>()
    private var lastLogged = ""
    private var scannedPid: pid_t = 0

    private static let chromium: Set<String> = ["com.google.Chrome", "com.microsoft.edgemac", "com.brave.Browser", "company.thebrowser.Browser", "com.google.Chrome.canary", "com.vivaldi.Vivaldi"]
    static func isBrowser(_ bundle: String?) -> Bool {
        guard let b = bundle else { return false }
        return chromium.contains(b) || b == "com.apple.Safari" || b == "org.mozilla.firefox"
    }

    struct Hit { let kind: String; let element: AXUIElement }

    /// Se llama cada pocos segundos con un dock conectado. Solo trabaja si lo que suena es un navegador.
    func tick() {
        guard AXIsProcessTrusted(), now() >= nextScanAt, !scanning else { return }
        guard let app = AudioNow.sourceApp, AudioNow.current?.playing == true, Self.isBrowser(app.bundleIdentifier) else {
            publish([]); return
        }
        enable(app)
        scanning = true
        let pid = app.processIdentifier
        queue.async {
            let started = now()
            let (hits, nodes) = Self.scan(pid: pid)
            let took = now() - started
            DispatchQueue.main.async {
                self.scanning = false
                // Si la página es grande, se espacian las búsquedas para no cargar el equipo.
                self.nextScanAt = now() + max(2.0, took * 4)
                let kinds = SkipMatcher.order.filter { k in hits.contains { $0.kind == k } }
                let summary = kinds.joined(separator: ",")
                // Se anota la primera búsqueda de cada navegador y cada cambio (sin títulos ni direcciones).
                if summary != self.lastLogged || self.scannedPid != pid {
                    self.lastLogged = summary; self.scannedPid = pid
                    Log.info("skip scan found=[\(summary)] nodes=\(nodes) ms=\(Int(took * 1000))")
                }
                self.publish(kinds.map { SkipAction(kind: $0, label: SkipMatcher.labels[$0]!) })
            }
        }
    }

    private func publish(_ list: [SkipAction]) {
        guard list != available else { return }
        available = list
        DockStore.shared.changed()
    }

    /// Los navegadores Chromium solo exponen la página web cuando un cliente de accesibilidad lo pide.
    private func enable(_ app: NSRunningApplication) {
        let pid = app.processIdentifier
        guard !enhanced.contains(pid) else { return }
        enhanced.insert(pid)
        if Self.chromium.contains(app.bundleIdentifier ?? "") {
            let el = AXUIElementCreateApplication(pid)
            AXUIElementSetAttributeValue(el, "AXManualAccessibility" as CFString, kCFBooleanTrue)
            AXUIElementSetAttributeValue(el, "AXEnhancedUserInterface" as CFString, kCFBooleanTrue)
            nextScanAt = now() + 1.5
        }
    }

    static func scan(pid: pid_t) -> ([Hit], Int) {
        let app = AXUIElementCreateApplication(pid)
        AXUIElementSetMessagingTimeout(app, 0.25)
        var v: CFTypeRef?
        guard AXUIElementCopyAttributeValue(app, kAXWindowsAttribute as CFString, &v) == .success, let windows = v as? [AXUIElement] else { return ([], 0) }
        let names = [kAXRoleAttribute, kAXTitleAttribute, kAXDescriptionAttribute, kAXChildrenAttribute, "AXDOMClassList", kAXValueAttribute] as CFArray
        var stack: [(AXUIElement, Int)] = windows.prefix(3).reversed().map { ($0, 0) }
        var hits: [Hit] = [], nodes = 0
        let deadline = now() + 1.5
        let skipRoles: Set<String> = ["AXMenuBar", "AXToolbar", "AXMenu", "AXTable", "AXOutline"]

        func read(_ e: AXUIElement) -> [Any]? {
            var out: CFArray?
            guard AXUIElementCopyMultipleAttributeValues(e, names, AXCopyMultipleAttributeOptions(rawValue: 0), &out) == .success else { return nil }
            return out as? [Any]
        }
        while let (e, depth) = stack.popLast(), nodes < 7000, now() < deadline {
            nodes += 1
            guard let a = read(e), a.count == 6 else { continue }
            let role = a[0] as? String ?? ""
            if skipRoles.contains(role) { continue }
            let classes = a[4] as? [String] ?? []
            let children = a[3] as? [AXUIElement] ?? []
            if role == "AXButton" || role == "AXLink" || classes.contains(where: { $0.contains("skip") }) {
                var texts = [a[1] as? String, a[2] as? String].compactMap { $0 }.filter { !$0.isEmpty }
                if texts.isEmpty { // el rótulo suele estar en un texto hijo
                    for c in children.prefix(6) {
                        if let ca = read(c), ca.count == 6 { texts += [ca[5] as? String, ca[1] as? String, ca[2] as? String].compactMap { $0 }.filter { !$0.isEmpty } }
                    }
                }
                if let kind = SkipMatcher.kind(texts: texts, domClasses: classes) { hits.append(Hit(kind: kind, element: e)) }
            }
            if depth < 40 { for c in children.reversed() { stack.append((c, depth + 1)) } }
        }
        return (hits, nodes)
    }

    private static func frame(_ e: AXUIElement) -> CGRect? {
        var p: CFTypeRef?, s: CFTypeRef?
        guard AXUIElementCopyAttributeValue(e, kAXPositionAttribute as CFString, &p) == .success,
              AXUIElementCopyAttributeValue(e, kAXSizeAttribute as CFString, &s) == .success else { return nil }
        var point = CGPoint.zero, size = CGSize.zero
        guard AXValueGetValue(p as! AXValue, .cgPoint, &point), AXValueGetValue(s as! AXValue, .cgSize, &size), size.width > 4, size.height > 4 else { return nil }
        return CGRect(origin: point, size: size)
    }

    /// Pulsa el botón pedido: trae el navegador al frente, lo vuelve a localizar y hace un clic real en él.
    func press(_ kind: String, done reply: @escaping (Bool, String) -> Void) {
        let label = SkipMatcher.labels[kind] ?? trd("Saltar")
        Log.info("skip requested kind=\(kind.truncated(10))")
        let done: (Bool, String) -> Void = { ok, text in
            if !ok { Log.info("skip failed: \(text)") }
            reply(ok, text)
        }
        guard AXIsProcessTrusted() else { return done(false, trd("Falta Accesibilidad en el Mac")) }
        guard !Controls.screenIsLocked else { return done(false, trd("El Mac está bloqueado")) }
        guard let app = AudioNow.sourceApp, Self.isBrowser(app.bundleIdentifier), let url = app.bundleURL else { return done(false, trd("No hay un navegador reproduciendo")) }
        let wasFront = NSWorkspace.shared.frontmostApplication?.processIdentifier == app.processIdentifier
        let pid = app.processIdentifier
        NSWorkspace.shared.openApplication(at: url, configuration: NSWorkspace.OpenConfiguration()) { _, _ in
            self.queue.asyncAfter(deadline: .now() + (wasFront ? 0.05 : 0.5)) {
                guard let hit = Self.scan(pid: pid).0.first(where: { $0.kind == kind }) else {
                    return DispatchQueue.main.async { done(false, trd("El botón «{0}» ya no está", trd(label))) }
                }
                let target = Self.frame(hit.element)
                DispatchQueue.main.async {
                    guard NSWorkspace.shared.frontmostApplication?.processIdentifier == pid else { return done(false, trd("No pude traer el navegador al frente")) }
                    if let r = target {
                        let before = CGEvent(source: nil)?.location
                        let c = CGPoint(x: r.midX, y: r.midY)
                        for type in [CGEventType.mouseMoved, .leftMouseDown, .leftMouseUp] {
                            CGEvent(mouseEventSource: nil, mouseType: type, mouseCursorPosition: c, mouseButton: .left)?.post(tap: .cghidEventTap)
                            usleep(30_000)
                        }
                        if let before { CGWarpMouseCursorPosition(before) }
                    } else {
                        AXUIElementPerformAction(hit.element, kAXPressAction as CFString)
                    }
                    Log.info("skip pressed kind=\(kind) click=\(target != nil)")
                    self.nextScanAt = now() + 0.8
                    self.publish(self.available.filter { $0.kind != kind })
                    done(true, trd(label))
                }
            }
        }
    }
}
