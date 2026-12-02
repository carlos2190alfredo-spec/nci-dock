import Foundation
import AppKit
import IOKit.pwr_mgt
import ServiceManagement
import ApplicationServices
import DockCore
import Darwin

// MARK: - Lanzador: apps instaladas (lista que construye el Mac; el teléfono solo envía su identificador)

enum InstalledApps {
    private static var cache: [String: URL] = [:]
    private static var names: [String: String] = [:]
    private static var scannedAt = 0.0
    private static var icons: [String: Data] = [:]

    private static func scan() {
        if now() - scannedAt < 60, !cache.isEmpty { return }
        scannedAt = now()
        var found: [String: URL] = [:], titles: [String: String] = [:]
        let fm = FileManager.default
        let roots = ["/Applications", "/System/Applications", "/System/Applications/Utilities", NSHomeDirectory() + "/Applications"]
        func add(_ url: URL) {
            guard let b = Bundle(url: url), let id = b.bundleIdentifier, found[id] == nil else { return }
            if (b.infoDictionary?["LSUIElement"] as? Bool) == true || (b.infoDictionary?["LSBackgroundOnly"] as? Bool) == true { return }
            found[id] = url
            titles[id] = fm.displayName(atPath: url.path).replacingOccurrences(of: ".app", with: "")
        }
        for root in roots {
            for name in (try? fm.contentsOfDirectory(atPath: root)) ?? [] {
                let url = URL(fileURLWithPath: root).appendingPathComponent(name)
                if name.hasSuffix(".app") { add(url) }
                else { // carpetas de un nivel (p. ej. «Adobe …»)
                    for sub in (try? fm.contentsOfDirectory(atPath: url.path)) ?? [] where sub.hasSuffix(".app") { add(url.appendingPathComponent(sub)) }
                }
            }
        }
        add(URL(fileURLWithPath: "/System/Library/CoreServices/Finder.app"))
        cache = found; names = titles
    }

    /// Envía como máximo 30 iconos nuevos por respuesta para no superar el tamaño de trama; el teléfono pide el resto.
    static func list(known: Set<String>) -> [LaunchableApp] {
        scan()
        let running = Set(NSWorkspace.shared.runningApplications.compactMap { $0.bundleIdentifier })
        var budget = 30
        return cache.keys.sorted { (names[$0] ?? $0).localizedCaseInsensitiveCompare(names[$1] ?? $1) == .orderedAscending }.map { id in
            var icon: Data?
            if !known.contains(id), budget > 0 {
                if icons[id] == nil, let url = cache[id] { icons[id] = AppControl.png(NSWorkspace.shared.icon(forFile: url.path)) }
                icon = icons[id]; if icon != nil { budget -= 1 }
            }
            return LaunchableApp(key: id, name: (names[id] ?? id).truncated(40), running: running.contains(id), icon: icon?.base64EncodedString())
        }
    }

    static func launch(_ key: String, done: @escaping (Bool, String) -> Void) {
        scan()
        guard let url = cache[key] else { return done(false, trd("Esa app no está instalada en el Mac")) }
        let name = names[key] ?? key
        Log.info("launch app")
        let cfg = NSWorkspace.OpenConfiguration(); cfg.activates = true
        NSWorkspace.shared.openApplication(at: url, configuration: cfg) { _, e in
            DispatchQueue.main.async { done(e == nil, e == nil ? trd("Abriendo {0}", name) : trd("No se pudo abrir {0}", name)) }
        }
    }
}

// MARK: - Qué está sonando (aserciones de energía de coreaudiod; API pública, sin permisos)

enum AudioNow {
    private static func parent(_ pid: pid_t) -> pid_t {
        var info = proc_bsdinfo()
        return proc_pidinfo(pid, PROC_PIDTBSDINFO, 0, &info, Int32(MemoryLayout<proc_bsdinfo>.size)) > 0 ? pid_t(info.pbi_ppid) : 0
    }

    private static func app(for pid: pid_t) -> NSRunningApplication? {
        // Los navegadores reproducen desde un proceso auxiliar: se sube hasta la app con ventana.
        var p = pid
        for _ in 0..<5 where p > 1 {
            if let a = NSRunningApplication(processIdentifier: p), a.activationPolicy == .regular { return a }
            p = parent(p)
        }
        var buf = [CChar](repeating: 0, count: 4096)
        if proc_pidpath(pid, &buf, UInt32(buf.count)) > 0 {
            let path = String(cString: buf)
            if let r = path.range(of: ".app/") {
                let bundle = String(path[..<r.lowerBound]) + ".app"
                return NSWorkspace.shared.runningApplications.first { $0.bundleURL?.path == bundle }
            }
        }
        return nil
    }

    /// Apps que ahora mismo envían audio a una salida.
    static func playing() -> [NSRunningApplication] {
        var raw: Unmanaged<CFDictionary>?
        guard IOPMCopyAssertionsByProcess(&raw) == kIOReturnSuccess, let dict = raw?.takeRetainedValue() as? [NSNumber: [[String: Any]]] else { return [] }
        var out: [NSRunningApplication] = []
        for (_, list) in dict {
            for a in list {
                let resources = a["ResourcesUsed"] as? [String] ?? []
                let name = a[kIOPMAssertionNameKey] as? String ?? ""
                guard resources.contains("audio-out") || (name.hasPrefix("com.apple.audio") && name.contains("Speaker")) else { continue }
                guard let origin = (a["AssertionOnBehalfOfPID"] as? Int) ?? (a["AssertOnBehalfOfPID"] as? Int), let found = app(for: pid_t(origin)),
                      !out.contains(where: { $0.processIdentifier == found.processIdentifier }) else { continue }
                out.append(found)
            }
        }
        return out
    }

    /// Título de la ventana de la app que suena (Chrome y otros lo marcan en accesibilidad). Requiere Accesibilidad.
    private static func windowTitle(_ a: NSRunningApplication) -> String? {
        guard AXIsProcessTrusted() else { return nil }
        let el = AXUIElementCreateApplication(a.processIdentifier)
        AXUIElementSetMessagingTimeout(el, 0.2)
        var v: CFTypeRef?
        guard AXUIElementCopyAttributeValue(el, kAXWindowsAttribute as CFString, &v) == .success, let windows = v as? [AXUIElement] else { return nil }
        let titles = windows.compactMap { w -> String? in
            var t: CFTypeRef?
            return AXUIElementCopyAttributeValue(w, kAXTitleAttribute as CFString, &t) == .success ? t as? String : nil
        }.filter { !$0.isEmpty }
        let marked = titles.first { t in ["Audio playing", "Reproduciendo audio", "Se está reproduciendo audio"].contains { t.contains($0) } }
        // Sin marca solo se usa el título si no hay ambigüedad.
        guard var title = marked ?? (titles.count == 1 ? titles[0] : nil) else { return nil }
        for cut in [" - Audio playing", " - Reproduciendo audio", " - Se está reproduciendo audio", " - Google Chrome", " — Mozilla Firefox"] {
            if let r = title.range(of: cut) { title = String(title[..<r.lowerBound]) }
        }
        return title
    }

    private static var last: NowPlaying?
    private static var lastPid: pid_t = 0
    static var current: NowPlaying? { last }
    static var sourceApp: NSRunningApplication? { lastPid > 0 ? NSRunningApplication(processIdentifier: lastPid) : nil }

    /// YouTube ignora la tecla «siguiente» en un video suelto: se usa su atajo Mayús+N (anterior: Mayús+P, en listas).
    /// Devuelve false si lo que suena no es YouTube en un navegador, para usar la tecla multimedia normal.
    static func youtubeStep(next: Bool, done: @escaping (Bool, String) -> Void) -> Bool {
        guard AXIsProcessTrusted(), let a = sourceApp, BrowserSkip.isBrowser(a.bundleIdentifier), let url = a.bundleURL,
              last?.title?.contains("YouTube") == true else { return false }
        if Controls.screenIsLocked { done(false, trd("El Mac está bloqueado")); return true }
        let front = NSWorkspace.shared.frontmostApplication?.processIdentifier == a.processIdentifier
        NSWorkspace.shared.openApplication(at: url, configuration: NSWorkspace.OpenConfiguration()) { _, _ in
            DispatchQueue.main.asyncAfter(deadline: .now() + (front ? 0.08 : 0.5)) {
                guard NSWorkspace.shared.frontmostApplication?.processIdentifier == a.processIdentifier else { return done(false, trd("No pude traer el navegador al frente")) }
                Controls.tap(next ? 45 : 35, flags: [.maskShift])
                Log.info("youtube step next=\(next)")
                done(true, next ? trd("Siguiente video") : trd("Video anterior"))
            }
        }
        return true
    }

    /// Devuelve true si cambió algo. Al pausar, conserva la última app como «en pausa».
    @discardableResult
    static func refresh() -> Bool {
        let list = playing()
        var new: NowPlaying?
        if let a = list.first(where: { $0.processIdentifier == lastPid }) ?? list.first {
            lastPid = a.processIdentifier
            new = NowPlaying(app: (a.localizedName ?? "Mac").truncated(30), title: windowTitle(a)?.truncated(110), playing: true)
        } else if var old = last, NSRunningApplication(processIdentifier: lastPid) != nil {
            old.playing = false; new = old
        }
        let changed = new != last
        last = new
        return changed
    }

    /// Retrocede o avanza: trae al frente la app que suena y pulsa la flecha (YouTube salta 5 s, Netflix 10 s).
    static func seek(forward: Bool, done: @escaping (Bool, String) -> Void) {
        guard AXIsProcessTrusted() else { return done(false, trd("Falta Accesibilidad en el Mac")) }
        guard lastPid > 0, let a = NSRunningApplication(processIdentifier: lastPid), let url = a.bundleURL else { return done(false, trd("No sé qué app está sonando")) }
        if Controls.screenIsLocked { return done(false, trd("El Mac está bloqueado")) }
        let front = NSWorkspace.shared.frontmostApplication?.processIdentifier == lastPid
        NSWorkspace.shared.openApplication(at: url, configuration: NSWorkspace.OpenConfiguration()) { _, _ in
            DispatchQueue.main.asyncAfter(deadline: .now() + (front ? 0.05 : 0.45)) {
                guard NSWorkspace.shared.frontmostApplication?.processIdentifier == a.processIdentifier else { return done(false, trd("No pude traer la app al frente")) }
                Controls.tap(forward ? 124 : 123, flags: [.maskSecondaryFn, .maskNumericPad])
                done(true, forward ? trd("Avanzar") : trd("Retroceder"))
            }
        }
    }
}

// MARK: - Energía

enum Power {
    /// sleep | restart | shutdown. Cierre normal: las apps con cambios sin guardar pueden detenerlo.
    static func perform(_ op: String, done: @escaping (Bool, String) -> Void) {
        Log.info("power op=\(op)")
        switch op {
        case "sleep":
            let p = Process(); p.executableURL = URL(fileURLWithPath: "/usr/bin/pmset"); p.arguments = ["sleepnow"]
            done((try? p.run()) != nil, trd("Suspendiendo el Mac"))
        case "restart", "shutdown":
            // La primera vez macOS pide permiso para controlar «System Events».
            let verb = op == "restart" ? "restart" : "shut down"
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) {
                var err: NSDictionary?
                NSAppleScript(source: "tell application \"System Events\" to \(verb)")?.executeAndReturnError(&err)
                if let err {
                    let code = err[NSAppleScript.errorNumber] as? Int ?? 0
                    done(false, code == -1743 ? trd("Permite a NCI Dock controlar «System Events» en Privacidad › Automatización") : trd("macOS no aceptó la orden ({0})", code))
                } else {
                    done(true, op == "restart" ? trd("Reiniciando el Mac") : trd("Apagando el Mac"))
                }
            }
        default:
            done(false, trd("Orden desconocida"))
        }
    }

    /// Pide por adelantado el permiso de Automatización sin apagar nada.
    static func preflightPermission() -> Bool {
        var err: NSDictionary?
        NSAppleScript(source: "tell application \"System Events\" to get name")?.executeAndReturnError(&err)
        return err == nil
    }
}

/// Ahorro de batería (modo de bajo consumo). Cambiarlo exige administrador: se usa `sudo -n` con dos órdenes
/// exactas que la persona autoriza una vez con `scripts/permiso-ahorro.sh`. Sin esa regla no se pide ni se
/// guarda ninguna contraseña: simplemente falla.
enum LowPower {
    private static var running = false

    static var active: Bool { ProcessInfo.processInfo.isLowPowerModeEnabled }

    static func startObserving() {
        NotificationCenter.default.addObserver(forName: .NSProcessInfoPowerStateDidChange, object: nil, queue: .main) { _ in
            DockStore.shared.changed()
        }
    }

    static func set(_ on: Bool, done: @escaping (Bool, String) -> Void) {
        let state = on ? trd("activado") : trd("desactivado")
        if active == on { return done(true, trd("El ahorro de batería ya estaba {0}", state)) }
        guard !running else { return done(false, trd("Espera: se está cambiando el ahorro de batería")) }
        running = true
        Log.info("low power set=\(on)")
        DispatchQueue.global().async {
            let p = Process()
            p.executableURL = URL(fileURLWithPath: "/usr/bin/sudo")
            // -n: nunca pide contraseña. Argumentos fijos, sin intérprete de comandos.
            p.arguments = ["-n", "/usr/bin/pmset", "-a", "lowpowermode", on ? "1" : "0"]
            p.standardOutput = FileHandle.nullDevice; p.standardError = FileHandle.nullDevice
            let ended = DispatchSemaphore(value: 0)
            p.terminationHandler = { _ in ended.signal() }
            guard (try? p.run()) != nil else { return finish(false, trd("No se pudo cambiar el ahorro de batería"), done) }
            if ended.wait(timeout: .now() + 10) == .timedOut {
                p.terminate()
                return finish(false, trd("El Mac no respondió al cambiar el ahorro de batería"), done)
            }
            guard p.terminationStatus == 0 else {
                return finish(false, trd("Falta el permiso en el Mac: ejecuta una vez scripts/permiso-ahorro.sh (ver README)"), done)
            }
            // Solo se da por hecho si el Mac informa el estado nuevo.
            for _ in 0..<10 {
                if ProcessInfo.processInfo.isLowPowerModeEnabled == on { return finish(true, trd("Ahorro de batería {0}", state), done) }
                Thread.sleep(forTimeInterval: 0.3)
            }
            finish(false, trd("La orden terminó, pero el Mac no cambió el ahorro de batería"), done)
        }
    }

    private static func finish(_ ok: Bool, _ text: String, _ done: @escaping (Bool, String) -> Void) {
        DispatchQueue.main.async {
            running = false
            Log.info("low power result ok=\(ok) active=\(active)")
            DockStore.shared.changed()
            done(ok, text)
        }
    }
}

// MARK: - Arranque automático

/// LaunchAgent de usuario en ~/Library/LaunchAgents: abre NCI Dock al iniciar sesión (encendido o reinicio) y lo
/// vuelve a abrir si se cierra de forma inesperada. «Salir» desde el menú no se reabre. En reposo la app sigue
/// viva y se reconecta al despertar. No puede ejecutarse antes de que inicies sesión.
///
/// Se descartó SMAppService: con la firma local, al actualizar la app macOS la bloqueaba al arrancar
/// («Launch Constraint Violation»).
enum AutoStart {
    static let label = "com.nciautomation.dock.autostart"
    private static var url: URL { FileManager.default.homeDirectoryForCurrentUser.appendingPathComponent("Library/LaunchAgents/\(label).plist") }
    private static var domain: String { "gui/\(getuid())" }

    @discardableResult
    private static func launchctl(_ args: [String]) -> Bool {
        let p = Process()
        p.executableURL = URL(fileURLWithPath: "/bin/launchctl"); p.arguments = args
        p.standardOutput = FileHandle.nullDevice; p.standardError = FileHandle.nullDevice
        guard (try? p.run()) != nil else { return false }
        p.waitUntilExit()
        return p.terminationStatus == 0
    }

    static var loaded: Bool { launchctl(["print", "\(domain)/\(label)"]) }
    private static var cachedEnabled: Bool?
    static var enabled: Bool {
        if let c = cachedEnabled { return c }
        let v = FileManager.default.fileExists(atPath: url.path) && loaded
        cachedEnabled = v
        return v
    }
    static var statusText: String { enabled ? tr("activo") : tr("apagado") }
    static var launchedByAgent: Bool { ProcessInfo.processInfo.environment["XPC_SERVICE_NAME"] == label }

    /// Retira el registro antiguo (SMAppService) de la 0.4 preliminar.
    private static func removeLegacy() {
        let old = SMAppService.agent(plistName: "com.nciautomation.dock.agent.plist")
        if old.status == .enabled || old.status == .requiresApproval { try? old.unregister() }
        if SMAppService.mainApp.status == .enabled { try? SMAppService.mainApp.unregister() }
    }

    static func set(_ on: Bool) {
        removeLegacy()
        cachedEnabled = nil
        if on {
            let plist: [String: Any] = [
                "Label": label,
                "ProgramArguments": ["/Applications/NCIDock.app/Contents/MacOS/NCIDockHelper"],
                "RunAtLoad": true,
                "KeepAlive": ["SuccessfulExit": false],
                "ProcessType": "Interactive",
                "LimitLoadToSessionType": "Aqua",
                "ThrottleInterval": 5,
            ]
            do {
                try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
                let data = try PropertyListSerialization.data(fromPropertyList: plist, format: .xml, options: 0)
                if (try? Data(contentsOf: url)) != data { try data.write(to: url, options: .atomic) }
                if !loaded { launchctl(["bootstrap", domain, url.path]) }
            } catch { Log.info("autostart error: \(error.localizedDescription)") }
        } else {
            // Si esta copia la gestiona launchd, «bootout» la cerraría: basta con borrar el archivo.
            try? FileManager.default.removeItem(at: url)
            if !launchedByAgent { launchctl(["bootout", "\(domain)/\(label)"]) }
        }
        cachedEnabled = nil
        Log.info("autostart set=\(on) active=\(enabled)")
    }

    /// Si se abrió a mano, cede el sitio a la copia que gestiona launchd (la que se reabre si algo falla).
    /// Devuelve true si esta copia debe terminar. Como máximo una vez por minuto, para no entrar en bucle.
    static func handOffToAgent() -> Bool {
        guard enabled, !launchedByAgent else { return false }
        let last = UserDefaults.standard.double(forKey: "agentHandoffAt")
        guard now() - last > 60 else { return false }
        UserDefaults.standard.set(now(), forKey: "agentHandoffAt")
        let p = Process()
        p.executableURL = URL(fileURLWithPath: "/bin/sh")
        // Si launchd no la arranca, se abre de la forma normal: la app nunca debe quedarse cerrada.
        p.arguments = ["-c", "sleep 1.5; /bin/launchctl kickstart \(domain)/\(label); sleep 6; /usr/bin/pgrep -x NCIDockHelper >/dev/null || /usr/bin/open /Applications/NCIDock.app"]
        guard (try? p.run()) != nil else { return false }
        Log.info("handing off to launch agent")
        return true
    }
}
