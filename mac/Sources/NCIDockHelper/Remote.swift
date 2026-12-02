import Foundation
import AppKit
import ApplicationServices
import DockCore

// MARK: - Apps abiertas (NSWorkspace; minimizar usa la API de Accesibilidad)

enum AppControl {
    private static var iconCache: [String: Data] = [:]

    private static func regularApps() -> [NSRunningApplication] {
        NSWorkspace.shared.runningApplications.filter { $0.activationPolicy == .regular && !$0.isTerminated }
    }

    /// `known`: claves de iconos que el teléfono ya tiene, para no reenviarlos.
    static func list(known: Set<String>) -> [RunningApp] {
        let front = NSWorkspace.shared.frontmostApplication?.processIdentifier
        let trusted = AXIsProcessTrusted()
        return regularApps().map { a in
            let key = a.bundleIdentifier ?? a.localizedName ?? "\(a.processIdentifier)"
            var minimized = false
            if trusted {
                let w = windows(a.processIdentifier)
                minimized = !w.isEmpty && w.allSatisfy { isMinimized($0) }
            }
            return RunningApp(pid: Int(a.processIdentifier), key: key, name: (a.localizedName ?? key).truncated(40),
                              active: a.processIdentifier == front, hidden: a.isHidden, minimized: minimized,
                              canQuit: key != "com.apple.finder",
                              icon: known.contains(key) ? nil : icon(a, key: key)?.base64EncodedString())
        }.sorted { ($0.active ? 0 : 1, $0.name.lowercased()) < ($1.active ? 0 : 1, $1.name.lowercased()) }
    }

    private static func icon(_ a: NSRunningApplication, key: String) -> Data? {
        if let d = iconCache[key] { return d }
        guard let img = a.icon, let d = png(img) else { return nil }
        iconCache[key] = d
        return d
    }

    static func png(_ img: NSImage) -> Data? {
        let side = 72
        guard let rep = NSBitmapImageRep(bitmapDataPlanes: nil, pixelsWide: side, pixelsHigh: side, bitsPerSample: 8, samplesPerPixel: 4,
                                         hasAlpha: true, isPlanar: false, colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0) else { return nil }
        NSGraphicsContext.saveGraphicsState()
        NSGraphicsContext.current = NSGraphicsContext(bitmapImageRep: rep)
        img.draw(in: NSRect(x: 0, y: 0, width: side, height: side))
        NSGraphicsContext.restoreGraphicsState()
        return rep.representation(using: .png, properties: [:])
    }

    private static func windows(_ pid: pid_t) -> [AXUIElement] {
        let el = AXUIElementCreateApplication(pid)
        AXUIElementSetMessagingTimeout(el, 0.25) // una app colgada no bloquea al auxiliar
        var v: CFTypeRef?
        guard AXUIElementCopyAttributeValue(el, kAXWindowsAttribute as CFString, &v) == .success, let list = v as? [AXUIElement] else { return [] }
        return list
    }

    private static func isMinimized(_ w: AXUIElement) -> Bool {
        var v: CFTypeRef?
        return AXUIElementCopyAttributeValue(w, kAXMinimizedAttribute as CFString, &v) == .success && (v as? Bool) == true
    }

    /// Operaciones de una lista cerrada sobre una app que ya está abierta. No hay «forzar salida».
    static func perform(pid: Int, key: String, op: String) -> (Bool, String) {
        // pid + clave evitan actuar sobre otro proceso si el identificador se reutilizó.
        guard let a = regularApps().first(where: { Int($0.processIdentifier) == pid && ($0.bundleIdentifier ?? $0.localizedName ?? "") == key }) else {
            return (false, trd("Esa app ya no está abierta"))
        }
        let name = a.localizedName ?? trd("La app")
        Log.info("app op=\(op)")
        switch op {
        case "activate":
            a.unhide()
            if AXIsProcessTrusted() {
                for w in windows(a.processIdentifier) where isMinimized(w) { AXUIElementSetAttributeValue(w, kAXMinimizedAttribute as CFString, kCFBooleanFalse) }
            }
            // openApplication activa de forma fiable desde una app en segundo plano.
            if let url = a.bundleURL { NSWorkspace.shared.openApplication(at: url, configuration: NSWorkspace.OpenConfiguration()) }
            else { a.activate(options: [.activateAllWindows]) }
            return (true, trd("Mostrando {0}", name))
        case "hide":
            if a.isHidden { return (true, trd("{0} ya está oculta", name)) }
            if a.hide() { return (true, trd("{0} oculta", name)) }
            // hide() puede devolver false desde una app en segundo plano: segundo intento por Accesibilidad.
            if AXIsProcessTrusted(),
               AXUIElementSetAttributeValue(AXUIElementCreateApplication(a.processIdentifier), kAXHiddenAttribute as CFString, kCFBooleanTrue) == .success {
                return (true, trd("{0} oculta", name))
            }
            return (false, trd("No se pudo ocultar {0}", name))
        case "minimize":
            guard AXIsProcessTrusted() else { return (false, trd("Minimizar necesita Accesibilidad en el Mac")) }
            let w = windows(a.processIdentifier)
            if w.isEmpty { return (false, trd("{0} no tiene ventanas que minimizar", name)) }
            var n = 0
            for x in w where AXUIElementSetAttributeValue(x, kAXMinimizedAttribute as CFString, kCFBooleanTrue) == .success { n += 1 }
            return n > 0 ? (true, trd("{0} minimizada", name)) : (false, trd("{0} no permitió minimizar", name))
        case "quit":
            if a.bundleIdentifier == "com.apple.finder" { return (false, trd("Finder no se cierra desde el dock")) }
            // Cierre normal: la app puede pedir guardar antes de salir.
            return a.terminate() ? (true, trd("Se pidió a {0} que se cierre", name)) : (false, trd("{0} no aceptó cerrarse", name))
        default:
            return (false, trd("Operación desconocida"))
        }
    }
}

// MARK: - Control remoto (CGEvent; requiere Accesibilidad)

/// Solo funciona si la persona lo enciende en el Mac. Modo temporal: se apaga tras 10 min sin uso. Modo permanente
/// (elegido por la persona): no caduca y se reanuda solo. En ambos, mientras la pantalla está bloqueada o el Mac
/// en reposo no se admite ninguna orden. El texto escrito nunca se registra.
final class RemoteControl {
    static let shared = RemoteControl()
    static let idleLimit: Double = 10 * 60
    private(set) var enabledUntil: Double?
    private var timer: Timer?
    private var panel: NSPanel?
    private var dragging = false
    private var lastClickAt = 0.0
    private var lastClickPoint = CGPoint.zero
    private var clickCount: Int64 = 1
    var onChange: (() -> Void)?

    var isOn: Bool { (enabledUntil ?? 0) > now() }
    var state: RemoteState { RemoteState(enabled: isOn, expiresAt: isOn && !Prefs.remotePermanent ? enabledUntil : nil, allowed: AXIsProcessTrusted()) }
    private var bannerHide: DispatchWorkItem?

    static var screenLocked: Bool {
        (CGSessionCopyCurrentDictionary() as? [String: Any])?["CGSSessionScreenIsLocked"] as? Bool ?? false
    }

    /// En modo permanente, vuelve a encender cuando se puede (arranque, desbloqueo, despertar, permiso concedido).
    func resumeIfPermanent() {
        guard Prefs.remotePermanent, !isOn, AXIsProcessTrusted(), !Self.screenLocked else { return }
        enable()
    }

    /// La persona lo detiene: se apaga también el modo permanente.
    func stopByUser(_ why: String) {
        Prefs.remotePermanent = false
        disable(why)
    }

    private init() {
        DistributedNotificationCenter.default().addObserver(forName: Notification.Name("com.apple.screenIsLocked"), object: nil, queue: .main) { [weak self] _ in
            self?.disable("pantalla bloqueada")
        }
        DistributedNotificationCenter.default().addObserver(forName: Notification.Name("com.apple.screenIsUnlocked"), object: nil, queue: .main) { [weak self] _ in
            DispatchQueue.main.asyncAfter(deadline: .now() + 1) { self?.resumeIfPermanent() }
        }
        NSWorkspace.shared.notificationCenter.addObserver(forName: NSWorkspace.didWakeNotification, object: nil, queue: .main) { [weak self] _ in
            DispatchQueue.main.asyncAfter(deadline: .now() + 4) { self?.resumeIfPermanent() }
        }
        NSWorkspace.shared.notificationCenter.addObserver(forName: NSWorkspace.willSleepNotification, object: nil, queue: .main) { [weak self] _ in
            self?.disable("reposo")
        }
    }

    func enable() {
        guard AXIsProcessTrusted() else { Controls.requestAccessibility(); return }
        enabledUntil = Prefs.remotePermanent ? now() + 3_650 * 86_400 : now() + Self.idleLimit
        timer?.invalidate()
        timer = Timer.scheduledTimer(withTimeInterval: 5, repeats: true) { [weak self] _ in
            guard let self else { return }
            if !self.isOn { self.disable("inactividad") }
        }
        showBanner()
        // En modo permanente el aviso grande se retira solo; el icono de la barra de menús sigue indicando el control.
        if Prefs.remotePermanent {
            let hide = DispatchWorkItem { [weak self] in self?.panel?.orderOut(nil); self?.panel = nil }
            bannerHide?.cancel(); bannerHide = hide
            DispatchQueue.main.asyncAfter(deadline: .now() + 6, execute: hide)
        }
        Log.info("remote control on permanent=\(Prefs.remotePermanent)")
        changed()
    }

    func disable(_ why: String) {
        guard enabledUntil != nil else { return }
        if dragging { mouse(.leftMouseUp, at: cursor()); dragging = false }
        enabledUntil = nil
        timer?.invalidate(); timer = nil
        panel?.orderOut(nil); panel = nil
        Log.info("remote control off: \(why)")
        changed()
    }

    private func changed() { onChange?(); DockStore.shared.changed() }

    /// Aviso siempre visible mientras el teléfono puede controlar el Mac.
    private func showBanner() {
        guard panel == nil, let screen = NSScreen.main else { return }
        let size = NSSize(width: 330, height: 40)
        let p = NSPanel(contentRect: NSRect(x: screen.visibleFrame.midX - size.width / 2, y: screen.visibleFrame.maxY - size.height - 6, width: size.width, height: size.height),
                        styleMask: [.nonactivatingPanel, .borderless], backing: .buffered, defer: false)
        p.level = .statusBar; p.isOpaque = false; p.backgroundColor = .clear
        p.collectionBehavior = [.canJoinAllSpaces, .fullScreenAuxiliary]
        let box = NSView(frame: NSRect(origin: .zero, size: size))
        box.wantsLayer = true; box.layer?.backgroundColor = NSColor(red: 0.45, green: 0.27, blue: 0.02, alpha: 0.96).cgColor; box.layer?.cornerRadius = 12
        let label = NSTextField(labelWithString: tr("● El dock puede controlar este Mac"))
        label.textColor = .white; label.font = .systemFont(ofSize: 13, weight: .semibold); label.frame = NSRect(x: 14, y: 11, width: 230, height: 18)
        let stop = NSButton(title: tr("Detener"), target: self, action: #selector(stopPressed))
        stop.bezelStyle = .rounded; stop.frame = NSRect(x: 244, y: 5, width: 78, height: 30)
        box.addSubview(label); box.addSubview(stop); p.contentView = box
        p.orderFrontRegardless()
        panel = p
    }

    @objc private func stopPressed() { stopByUser(tr("detenido en el Mac")) }

    // MARK: eventos

    private func cursor() -> CGPoint { CGEvent(source: nil)?.location ?? .zero }

    private func mouse(_ type: CGEventType, at p: CGPoint, button: CGMouseButton = .left, clicks: Int64 = 1) {
        let e = CGEvent(mouseEventSource: nil, mouseType: type, mouseCursorPosition: p, mouseButton: button)
        e?.setIntegerValueField(.mouseEventClickState, value: clicks)
        e?.post(tap: .cghidEventTap)
    }

    private func clamp(_ p: CGPoint) -> CGPoint {
        var ids = [CGDirectDisplayID](repeating: 0, count: 8); var n: UInt32 = 0
        CGGetActiveDisplayList(8, &ids, &n)
        let rects = ids.prefix(Int(n)).map { CGDisplayBounds($0) }
        if rects.contains(where: { $0.contains(p) }) || rects.isEmpty { return p }
        // Fuera de todas las pantallas: se limita a la que contiene el cursor actual.
        let c = cursor()
        let r = rects.first(where: { $0.contains(c) }) ?? rects[0]
        return CGPoint(x: min(max(p.x, r.minX), r.maxX - 1), y: min(max(p.y, r.minY), r.maxY - 1))
    }

    private static let keyCodes: [String: CGKeyCode] = [
        "return": 36, "tab": 48, "space": 49, "delete": 51, "escape": 53, "left": 123, "right": 124, "down": 125, "up": 126,
        "pageup": 116, "pagedown": 121, "home": 115, "end": 119, "forwarddelete": 117,
        "a": 0, "c": 8, "f": 3, "l": 37, "n": 45, "q": 12, "r": 15, "s": 1, "t": 17, "v": 9, "w": 13, "x": 7, "z": 6,
    ]
    private static let modifierFlags: [String: CGEventFlags] = ["cmd": .maskCommand, "ctrl": .maskControl, "opt": .maskAlternate, "shift": .maskShift, "fn": .maskSecondaryFn]

    private func key(_ code: CGKeyCode, flags: CGEventFlags) {
        for down in [true, false] {
            let e = CGEvent(keyboardEventSource: nil, virtualKey: code, keyDown: down)
            e?.flags = flags
            e?.post(tap: .cghidEventTap)
        }
    }

    private func type(_ text: String) {
        for ch in text {
            if ch == "\n" { key(36, flags: []); continue }
            if ch == "\t" { key(48, flags: []); continue }
            if ch.unicodeScalars.contains(where: { $0.value < 32 || $0.value == 127 }) { continue }
            var u = Array(String(ch).utf16)
            for down in [true, false] {
                let e = CGEvent(keyboardEventSource: nil, virtualKey: 0, keyDown: down)
                e?.flags = []
                e?.keyboardSetUnicodeString(stringLength: u.count, unicodeString: &u)
                e?.post(tap: .cghidEventTap)
            }
            usleep(2_000)
        }
    }

    /// Devuelve un mensaje solo cuando la orden se rechaza.
    func handle(_ c: ClientCommand) -> String? {
        guard isOn else { return trd("Activa el control remoto en el menú de NCI Dock del Mac") }
        guard AXIsProcessTrusted() else { return trd("Falta el permiso de Accesibilidad en el Mac") }
        if Self.screenLocked { return trd("El Mac está bloqueado") }
        if !Prefs.remotePermanent { enabledUntil = now() + Self.idleLimit }
        let dx = max(-2000, min(2000, c.dx ?? 0)), dy = max(-2000, min(2000, c.dy ?? 0))
        switch c.op {
        case "move":
            let p = cursor()
            let to = clamp(CGPoint(x: p.x + dx, y: p.y + dy))
            mouse(dragging ? .leftMouseDragged : .mouseMoved, at: to)
        case "click":
            let p = cursor(), t = now()
            clickCount = (t - lastClickAt < NSEvent.doubleClickInterval && hypot(p.x - lastClickPoint.x, p.y - lastClickPoint.y) < 6) ? min(clickCount + 1, 3) : 1
            lastClickAt = t; lastClickPoint = p
            mouse(.leftMouseDown, at: p, clicks: clickCount); mouse(.leftMouseUp, at: p, clicks: clickCount)
        case "doubleclick":
            let p = cursor()
            mouse(.leftMouseDown, at: p); mouse(.leftMouseUp, at: p)
            mouse(.leftMouseDown, at: p, clicks: 2); mouse(.leftMouseUp, at: p, clicks: 2)
        case "rightclick": mouse(.rightMouseDown, at: cursor(), button: .right); mouse(.rightMouseUp, at: cursor(), button: .right)
        case "dragstart": if !dragging { mouse(.leftMouseDown, at: cursor()); dragging = true }
        case "dragend": if dragging { mouse(.leftMouseUp, at: cursor()); dragging = false }
        case "scroll":
            CGEvent(scrollWheelEvent2Source: nil, units: .pixel, wheelCount: 2, wheel1: Int32(dy), wheel2: Int32(dx), wheel3: 0)?.post(tap: .cghidEventTap)
        case "key":
            guard let name = c.key, let code = Self.keyCodes[name] else { return trd("Tecla no permitida") }
            var flags: CGEventFlags = []
            for m in c.mods ?? [] { if let f = Self.modifierFlags[m] { flags.insert(f) } }
            if (123...126).contains(code) { flags.insert(.maskSecondaryFn); flags.insert(.maskNumericPad) } // necesario para Mission Control
            key(code, flags: flags)
        case "text":
            guard let t = c.text, !t.isEmpty else { return nil }
            type(String(t.prefix(500)))
        default:
            return trd("Orden desconocida")
        }
        return nil
    }
}
