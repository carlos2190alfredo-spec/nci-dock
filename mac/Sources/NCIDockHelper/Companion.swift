import Foundation
import AppKit
import ApplicationServices
import DockCore

// MARK: - Historial de decisiones (solo en este Mac, últimas 100)

final class DecisionHistory {
    static let shared = DecisionHistory()
    private(set) var records: [DecisionRecord] = []
    private var url: URL { HookIPC.supportDir.appendingPathComponent("history.json") }

    private init() {
        if let d = try? Data(contentsOf: url), let l = try? JSONDecoder().decode([DecisionRecord].self, from: d) { records = l }
    }

    func add(_ r: PendingRequest, outcome: String, via: String) {
        guard r.kind != .idle else { return }
        records.append(DecisionRecord(id: "\(r.id)@\(Int(now() * 1000))", at: now(), agent: r.agent, project: r.project, title: r.title,
                                      summary: r.safeSummary ?? Redactor.mask(r.summary).truncated(120), outcome: outcome, via: via))
        if records.count > 100 { records.removeFirst(records.count - 100) }
        try? FileManager.default.createDirectory(at: HookIPC.supportDir, withIntermediateDirectories: true)
        if let d = try? JSONEncoder().encode(records) { try? d.write(to: url, options: .atomic); chmod(url.path, 0o600) }
    }

    /// Lo más reciente primero.
    var recent: [DecisionRecord] { Array(records.suffix(60).reversed()) }
}

// MARK: - Controles según la app que está delante

final class ContextControls {
    static let shared = ContextControls()
    private(set) var state: ContextState?

    private func frontProfile() -> (NSRunningApplication, ContextCatalog.Profile)? {
        guard let app = NSWorkspace.shared.frontmostApplication, let bundle = app.bundleIdentifier else { return nil }
        let title = ContextCatalog.isBrowser(bundle) ? focusedTitle(app.processIdentifier) : nil
        return ContextCatalog.profile(bundleId: bundle, windowTitle: title).map { (app, $0) }
    }

    private func focusedTitle(_ pid: pid_t) -> String? {
        guard AXIsProcessTrusted() else { return nil }
        let el = AXUIElementCreateApplication(pid)
        AXUIElementSetMessagingTimeout(el, 0.15)
        var w: CFTypeRef?
        guard AXUIElementCopyAttributeValue(el, kAXFocusedWindowAttribute as CFString, &w) == .success, let window = w else { return nil }
        AXUIElementSetMessagingTimeout(window as! AXUIElement, 0.15) // el plazo es por elemento
        var t: CFTypeRef?
        guard AXUIElementCopyAttributeValue(window as! AXUIElement, kAXTitleAttribute as CFString, &t) == .success else { return nil }
        return t as? String
    }

    /// Devuelve true si cambió.
    @discardableResult
    func refresh() -> Bool {
        let new = frontProfile().map { ContextState($0.1) }
        guard new != state else { return false }
        state = new
        return true
    }

    /// Solo actúa si la app que está delante sigue siendo la del perfil que el teléfono mostraba.
    func press(profileId: String, buttonId: String) -> String? {
        guard AXIsProcessTrusted() else { return trd("Falta Accesibilidad en el Mac") }
        if Controls.screenIsLocked { return trd("El Mac está bloqueado") }
        guard let (_, profile) = frontProfile(), profile.id == profileId else { return trd("Esa app ya no está delante en el Mac") }
        guard let b = profile.buttons.first(where: { $0.id == buttonId }) else { return trd("Botón desconocido") }
        var flags: CGEventFlags = []
        if b.command { flags.insert(.maskCommand) }
        if b.shift { flags.insert(.maskShift) }
        if b.control { flags.insert(.maskControl) }
        if b.option { flags.insert(.maskAlternate) }
        if (123...126).contains(b.keyCode) { flags.insert(.maskSecondaryFn); flags.insert(.maskNumericPad) }
        Controls.tap(CGKeyCode(b.keyCode), flags: flags)
        Log.info("context button profile=\(profileId) id=\(b.id)")
        return nil
    }
}

// MARK: - Actualización del teléfono por cable

/// Copia al teléfono el APK que viene dentro de la app del Mac. No lo instala: la persona lo confirma en el teléfono.
enum PhoneUpdater {
    static var apk: URL? {
        guard let dir = Bundle.main.resourceURL?.appendingPathComponent("phone"),
              let files = try? FileManager.default.contentsOfDirectory(at: dir, includingPropertiesForKeys: nil) else { return nil }
        return files.first { $0.pathExtension == "apk" }
    }

    static var availableVersion: String? {
        guard let name = apk?.deletingPathExtension().lastPathComponent else { return nil }
        return name.split(separator: "-").first { $0.first?.isNumber == true }.map(String.init)
    }

    static var phoneVersion: String? {
        get { UserDefaults.standard.string(forKey: "phoneAppVersion") }
        set { UserDefaults.standard.set(newValue, forKey: "phoneAppVersion") }
    }

    private static func run(_ path: String, _ args: [String], timeout: Double) -> (Bool, String) {
        let p = Process(), pipe = Pipe()
        p.executableURL = URL(fileURLWithPath: path); p.arguments = args
        p.standardOutput = pipe; p.standardError = pipe
        guard (try? p.run()) != nil else { return (false, "") }
        let killer = DispatchWorkItem { if p.isRunning { p.terminate() } }
        DispatchQueue.global().asyncAfter(deadline: .now() + timeout, execute: killer)
        let data = pipe.fileHandleForReading.readDataToEndOfFile()
        p.waitUntilExit(); killer.cancel()
        return (p.terminationStatus == 0, String(decoding: data, as: UTF8.self))
    }

    static func copy(done: @escaping (Bool, String) -> Void) {
        guard let apk else { return done(false, tr("Esta compilación del Mac no incluye la app del teléfono.")) }
        guard let adb = USBBridge.adbPath else { return done(false, tr("Falta adb en este Mac.")) }
        DispatchQueue.global(qos: .userInitiated).async {
            func finish(_ ok: Bool, _ text: String) { DispatchQueue.main.async { Log.info("phone update copied=\(ok)"); done(ok, text) } }
            let serials = run(adb, ["devices", "-l"], timeout: 10).1.split(separator: "\n")
                .filter { $0.contains(" usb:") && $0.contains(" device ") }.compactMap { $0.split(separator: " ").first.map(String.init) }
            guard serials.count == 1, let serial = serials.first else {
                return finish(false, serials.isEmpty ? tr("Conecta el teléfono por cable y autoriza la depuración USB.") : tr("Hay varios teléfonos por cable: deja solo uno."))
            }
            let name = apk.lastPathComponent
            guard run(adb, ["-s", serial, "push", apk.path, "/sdcard/Download/\(name)"], timeout: 90).0 else {
                return finish(false, tr("No se pudo copiar el archivo al teléfono."))
            }
            _ = run(adb, ["-s", serial, "shell", "am", "start", "-a", "android.intent.action.VIEW_DOWNLOADS"], timeout: 10)
            finish(true, tr("Copiada en Descargas del teléfono: {0}.\n\nEn el teléfono ábrela desde Archivos y toca «Actualizar». No desinstales la app actual para conservar el emparejamiento.", name))
        }
    }
}
