import Foundation
import AppKit
import EventKit
import IOKit
import ApplicationServices
import DockCore
import Darwin

// MARK: - Métricas ampliadas (APIs públicas: Mach, getifaddrs, URLResourceValues; salud de batería vía IORegistry)

final class SystemSampler {
    static let shared = SystemSampler()
    private(set) var info = SystemInfo()
    private var prevCores: [(busy: UInt64, total: UInt64)] = []
    private var prevNet: (rx: UInt64, tx: UInt64, at: Double)?
    private var prevIf: [String: (UInt32, UInt32)] = [:]
    private var slowAt = 0.0

    func sample(cpu: Double) {
        info.cores = cores()
        network()
        info.cpuHistory = Array((info.cpuHistory + [cpu]).suffix(60))
        info.netHistory = Array((info.netHistory + [info.netDownBps]).suffix(60))
        memory()
        // Disco y salud de batería cambian despacio: cada 5 minutos.
        if now() - slowAt > 300 { slowAt = now(); disk(); batteryHealth() }
    }

    private func cores() -> [Double] {
        var count: natural_t = 0
        var data: processor_info_array_t?
        var dataCount: mach_msg_type_number_t = 0
        guard host_processor_info(mach_host_self(), PROCESSOR_CPU_LOAD_INFO, &count, &data, &dataCount) == KERN_SUCCESS, let data else { return [] }
        defer { vm_deallocate(mach_task_self_, vm_address_t(bitPattern: data), vm_size_t(Int(dataCount) * MemoryLayout<integer_t>.size)) }
        var now: [(UInt64, UInt64)] = []
        for i in 0..<Int(count) {
            let b = i * Int(CPU_STATE_MAX)
            func v(_ s: Int32) -> UInt64 { UInt64(UInt32(bitPattern: data[b + Int(s)])) }
            let busy = v(CPU_STATE_USER) + v(CPU_STATE_SYSTEM) + v(CPU_STATE_NICE)
            now.append((busy, busy + v(CPU_STATE_IDLE)))
        }
        defer { prevCores = now.map { (busy: $0.0, total: $0.1) } }
        guard prevCores.count == now.count else { return now.map { _ in 0 } }
        return zip(now, prevCores).map { cur, old in
            let total = Double(cur.1 &- old.total)
            return total > 0 ? min(100, (Double(cur.0 &- old.busy) / total * 100).rounded()) : 0
        }
    }

    private func network() {
        var ifa: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&ifa) == 0, let first = ifa else { return }
        defer { freeifaddrs(ifa) }
        var dRx: UInt64 = 0, dTx: UInt64 = 0
        var seen: [String: (UInt32, UInt32)] = [:]
        for p in sequence(first: first, next: { $0.pointee.ifa_next }) {
            let i = p.pointee
            guard let sa = i.ifa_addr, sa.pointee.sa_family == UInt8(AF_LINK), let d = i.ifa_data else { continue }
            let name = String(cString: i.ifa_name)
            guard name.hasPrefix("en") else { continue }
            let data = d.assumingMemoryBound(to: if_data.self).pointee
            seen[name] = (data.ifi_ibytes, data.ifi_obytes)
            if let old = prevIf[name] { // contadores de 32 bits: la resta con desbordamiento sigue siendo correcta
                dRx += UInt64(data.ifi_ibytes &- old.0); dTx += UInt64(data.ifi_obytes &- old.1)
            }
        }
        let t = now()
        if let prev = prevNet, t - prev.at > 0.5 {
            info.netDownBps = (Double(dRx) / (t - prev.at)).rounded()
            info.netUpBps = (Double(dTx) / (t - prev.at)).rounded()
        }
        prevIf = seen
        prevNet = (0, 0, t)
    }

    private func memory() {
        var stats = vm_statistics64()
        var count = mach_msg_type_number_t(MemoryLayout<vm_statistics64>.size / MemoryLayout<integer_t>.size)
        let r = withUnsafeMutablePointer(to: &stats) {
            $0.withMemoryRebound(to: integer_t.self, capacity: Int(count)) { host_statistics64(mach_host_self(), HOST_VM_INFO64, $0, &count) }
        }
        guard r == KERN_SUCCESS else { return }
        let gb = Double(vm_kernel_page_size) / 1_073_741_824
        func r1(_ v: Double) -> Double { (v * 10).rounded() / 10 }
        info.memAppGB = r1((Double(stats.internal_page_count) - Double(stats.purgeable_count)) * gb)
        info.memWiredGB = r1(Double(stats.wire_count) * gb)
        info.memCompressedGB = r1(Double(stats.compressor_page_count) * gb)
        info.memTotalGB = r1(Double(ProcessInfo.processInfo.physicalMemory) / 1_073_741_824)
    }

    private func disk() {
        let url = URL(fileURLWithPath: NSHomeDirectory())
        guard let v = try? url.resourceValues(forKeys: [.volumeAvailableCapacityForImportantUsageKey, .volumeTotalCapacityKey]) else { return }
        // Mismas unidades decimales que Finder.
        info.diskFreeGB = v.volumeAvailableCapacityForImportantUsage.map { (Double($0) / 1e9).rounded() }
        info.diskTotalGB = v.volumeTotalCapacity.map { (Double($0) / 1e9).rounded() }
    }

    private func batteryHealth() {
        let service = IOServiceGetMatchingService(kIOMainPortDefault, IOServiceMatching("AppleSmartBattery"))
        guard service != 0 else { return }
        defer { IOObjectRelease(service) }
        func int(_ k: String) -> Int? { IORegistryEntryCreateCFProperty(service, k as CFString, kCFAllocatorDefault, 0)?.takeRetainedValue() as? Int }
        info.batteryCycles = int("CycleCount")
        if let design = int("DesignCapacity"), design > 0, let full = int("NominalChargeCapacity") ?? int("AppleRawMaxCapacity") {
            info.batteryHealthPercent = min(100, Int((Double(full) / Double(design) * 100).rounded()))
        }
    }
}

// MARK: - Teclas multimedia, volumen y micrófono

enum Controls {
    /// Teclas del teclado (NX_KEYTYPE_*). Lista cerrada; requiere permiso de Accesibilidad.
    private static let keys: [String: Int32] = ["volup": 0, "voldown": 1, "mute": 7, "playpause": 16, "next": 17, "prev": 18]
    private static var cached = ControlState(volume: nil, outputMuted: nil, micMuted: nil, mediaKeysAllowed: false)
    private static var micLevelBeforeMute: Int { get { max(10, UserDefaults.standard.object(forKey: "micLevel") as? Int ?? 70) } set { UserDefaults.standard.set(newValue, forKey: "micLevel") } }

    static var accessibilityGranted: Bool { AXIsProcessTrusted() }
    static var screenIsLocked: Bool { RemoteControl.screenLocked }

    static func tap(_ code: CGKeyCode, flags: CGEventFlags) {
        for down in [true, false] {
            let e = CGEvent(keyboardEventSource: nil, virtualKey: code, keyDown: down)
            e?.flags = flags
            e?.post(tap: .cghidEventTap)
        }
    }

    /// Muestra la solicitud de macOS (solo cuando la persona activa la función desde el menú).
    static func requestAccessibility() {
        let opts = [kAXTrustedCheckOptionPrompt.takeUnretainedValue() as String: true] as CFDictionary
        _ = AXIsProcessTrustedWithOptions(opts)
    }

    static var state: ControlState { var s = cached; s.mediaKeysAllowed = accessibilityGranted; return s }

    /// Volumen mediante Standard Additions (no necesita permisos).
    @discardableResult
    static func refresh() -> Bool {
        var err: NSDictionary?
        guard let out = readScript?.executeAndReturnError(&err).stringValue else { return false }
        let p = out.components(separatedBy: ",")
        guard p.count == 3 else { return false }
        let new = ControlState(volume: Int(p[0]), outputMuted: Bool(p[1]), micMuted: Int(p[2]).map { $0 == 0 }, mediaKeysAllowed: accessibilityGranted)
        let changed = new != cached
        cached = new
        return changed
    }

    /// El guion de lectura se compila una sola vez (se ejecuta cada pocos segundos en el hilo principal).
    private static let readScript = NSAppleScript(source: "set v to get volume settings\nreturn (output volume of v as text) & \",\" & (output muted of v as text) & \",\" & (input volume of v as text)")

    private static func run(_ source: String) {
        var err: NSDictionary?
        NSAppleScript(source: source)?.executeAndReturnError(&err)
    }

    static func setVolume(_ level: Int) {
        run("set volume output volume \(max(0, min(100, level)))")
        if refresh() { DockStore.shared.changed() }
    }

    static func toggleOutputMute() {
        refresh()
        run("set volume output muted \(cached.outputMuted == true ? "false" : "true")")
        if refresh() { DockStore.shared.changed() }
    }

    /// Silencia el micrófono bajando el volumen de entrada del sistema. Devuelve false si el equipo no lo admite.
    static func toggleMic() -> Bool {
        refresh()
        guard let muted = cached.micMuted else { return false }
        if muted {
            run("set volume input volume \(micLevelBeforeMute)")
        } else {
            var err: NSDictionary?
            if let v = NSAppleScript(source: "input volume of (get volume settings)")?.executeAndReturnError(&err).int32Value, v > 0 { micLevelBeforeMute = Int(v) }
            run("set volume input volume 0")
        }
        _ = refresh()
        DockStore.shared.changed()
        return cached.micMuted == !muted
    }

    static func press(_ name: String) -> Bool {
        guard let code = keys[name], accessibilityGranted else { return false }
        for down in [true, false] {
            let flags = NSEvent.ModifierFlags(rawValue: down ? 0xA00 : 0xB00)
            let data1 = Int((code << 16) | ((down ? 0xA : 0xB) << 8))
            NSEvent.otherEvent(with: .systemDefined, location: .zero, modifierFlags: flags, timestamp: 0, windowNumber: 0,
                               context: nil, subtype: 8, data1: data1, data2: -1)?.cgEvent?.post(tap: .cghidEventTap)
        }
        if name.hasPrefix("vol") || name == "mute" {
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.3) { if refresh() { DockStore.shared.changed() } }
        }
        return true
    }

    /// Atajo de teclado estándar «Bloquear pantalla» (⌃⌘Q). Requiere Accesibilidad.
    static func lockScreen() -> Bool {
        guard accessibilityGranted else { return false }
        for down in [true, false] {
            let e = CGEvent(keyboardEventSource: nil, virtualKey: 12, keyDown: down)
            e?.flags = [.maskCommand, .maskControl]
            e?.post(tap: .cghidEventTap)
        }
        return true
    }
}

// MARK: - Mandos (lista de acciones aprobadas en el Mac)

final class ActionBoard {
    static let shared = ActionBoard()
    struct Item: Codable { var id: String; var kind: String; var title: String; var value: String }
    private(set) var items: [Item] = []
    private var lastRun: [String: Double] = [:]
    private var url: URL { HookIPC.supportDir.appendingPathComponent("actions.json") }

    static let builtins: [Item] = [
        Item(id: "mic", kind: "mic", title: trMark("Micrófono"), value: ""),
        Item(id: "mute", kind: "mute", title: trMark("Silenciar Mac"), value: ""),
        Item(id: "lock", kind: "lock", title: trMark("Bloquear pantalla"), value: ""),
    ]

    private init() {
        if let d = try? Data(contentsOf: url), let l = try? JSONDecoder().decode([Item].self, from: d) { items = l } else { items = Self.builtins }
    }

    private func save() {
        try? FileManager.default.createDirectory(at: HookIPC.supportDir, withIntermediateDirectories: true)
        if let d = try? JSONEncoder().encode(items) { try? d.write(to: url, options: .atomic); chmod(url.path, 0o600) }
        DockStore.shared.changed()
    }

    func add(kind: String, title: String, value: String) {
        guard items.count < 18, !items.contains(where: { $0.kind == kind && $0.value == value }) else { return }
        items.append(Item(id: UUID().uuidString, kind: kind, title: title.truncated(28), value: value)); save()
    }
    func remove(_ id: String) { items.removeAll { $0.id == id }; save() }
    func toggleBuiltin(_ id: String) {
        if items.contains(where: { $0.id == id }) { remove(id) }
        else if let b = Self.builtins.first(where: { $0.id == id }) { items.append(b); save() }
    }

    func published() -> [DockAction] {
        let c = Controls.state
        return items.map { DockAction(id: $0.id, kind: $0.kind, title: ["mic", "mute", "lock"].contains($0.kind) ? trd($0.title) : $0.title, active: $0.kind == "mic" ? c.micMuted : ($0.kind == "mute" ? c.outputMuted : nil)) }
    }

    /// Ejecuta una acción de la lista. El teléfono no puede aportar rutas, nombres ni argumentos.
    func run(_ id: String, done: @escaping (Bool, String) -> Void) {
        guard let item = items.first(where: { $0.id == id }) else { return done(false, trd("Ese botón ya no existe en el Mac")) }
        if now() - (lastRun[id] ?? 0) < 0.8 { return done(false, trd("Espera un momento")) }
        lastRun[id] = now()
        Log.info("action run kind=\(item.kind)")
        switch item.kind {
        case "mic":
            let ok = Controls.toggleMic()
            done(ok, ok ? (Controls.state.micMuted == true ? trd("Micrófono silenciado") : trd("Micrófono activo")) : trd("El micrófono actual no permite cambiar su volumen"))
        case "mute":
            Controls.toggleOutputMute(); done(true, Controls.state.outputMuted == true ? trd("Mac silenciado") : trd("Sonido activado"))
        case "lock":
            let ok = Controls.lockScreen(); done(ok, ok ? trd("Mac bloqueado") : trd("Falta el permiso de Accesibilidad en el Mac"))
        case "app":
            let u = URL(fileURLWithPath: item.value)
            guard FileManager.default.fileExists(atPath: u.path) else { return done(false, trd("La app ya no está en el Mac")) }
            NSWorkspace.shared.openApplication(at: u, configuration: NSWorkspace.OpenConfiguration()) { _, e in
                DispatchQueue.main.async { done(e == nil, e == nil ? trd("Abriendo {0}", item.title) : trd("No se pudo abrir")) }
            }
        case "shortcut":
            let p = Process()
            p.executableURL = URL(fileURLWithPath: "/usr/bin/shortcuts")
            p.arguments = ["run", item.value] // sin intérprete de comandos
            p.terminationHandler = { pr in
                DispatchQueue.main.async { done(pr.terminationStatus == 0, pr.terminationStatus == 0 ? trd("Atajo «{0}» ejecutado", item.title) : trd("El atajo terminó con error")) }
            }
            do { try p.run() } catch { done(false, trd("No se pudo ejecutar el atajo")) }
        default:
            done(false, trd("Acción desconocida"))
        }
    }

    static func availableShortcuts() -> [String] {
        let p = Process(); let pipe = Pipe()
        p.executableURL = URL(fileURLWithPath: "/usr/bin/shortcuts"); p.arguments = ["list"]; p.standardOutput = pipe
        guard (try? p.run()) != nil else { return [] }
        let d = pipe.fileHandleForReading.readDataToEndOfFile()
        p.waitUntilExit()
        return String(decoding: d, as: UTF8.self).split(separator: "\n").map(String.init).sorted()
    }
}

// MARK: - Próxima reunión (EventKit, opcional)

final class CalendarService {
    static let shared = CalendarService()
    private let store = EKEventStore()
    private var timer: Timer?
    private(set) var next: AgendaEvent?
    /// El enlace se queda en el Mac: el teléfono solo puede pedir «unirse» a la reunión mostrada.
    private var nextLink: URL?

    func join() -> (Bool, String) {
        guard enabled, authorized, let url = nextLink, let e = next else { return (false, trd("No hay una reunión con enlace")) }
        // Igual que en el aviso de la agenda: desde 10 minutos antes hasta que termina.
        guard e.start - now() <= 600, e.end > now() else { return (false, trd("Aún faltan más de 10 minutos")) }
        if Controls.screenIsLocked { return (false, trd("El Mac está bloqueado")) }
        Log.info("join meeting")
        return NSWorkspace.shared.open(url) ? (true, trd("Abriendo la reunión en el Mac")) : (false, trd("El Mac no pudo abrir el enlace"))
    }

    var enabled: Bool {
        get { UserDefaults.standard.bool(forKey: "calendarEnabled") }
        set { UserDefaults.standard.set(newValue, forKey: "calendarEnabled") }
    }

    private var authorized: Bool {
        let s = EKEventStore.authorizationStatus(for: .event)
        if #available(macOS 14.0, *) { return s == .fullAccess }
        return s == .authorized
    }

    var agenda: Agenda {
        if !enabled { return Agenda(status: "off", next: nil) }
        return authorized ? Agenda(status: "connected", next: next) : Agenda(status: "denied", next: nil)
    }

    func start() {
        NotificationCenter.default.addObserver(forName: .EKEventStoreChanged, object: store, queue: .main) { [weak self] _ in self?.refresh() }
        timer = Timer.scheduledTimer(withTimeInterval: 60, repeats: true) { [weak self] _ in self?.refresh() }
        refresh()
    }

    func toggle() {
        enabled.toggle()
        guard enabled, !authorized else { refresh(); DockStore.shared.changed(); return }
        let done: (Bool, Error?) -> Void = { [weak self] _, _ in DispatchQueue.main.async { self?.store.reset(); self?.refresh(); DockStore.shared.changed() } }
        if #available(macOS 14.0, *) { store.requestFullAccessToEvents(completion: done) } else { store.requestAccess(to: .event, completion: done) }
    }

    func refresh() {
        var found: AgendaEvent?
        var link: URL?
        if enabled && authorized {
            let from = Date(), to = Date().addingTimeInterval(36 * 3600)
            let ev = store.events(matching: store.predicateForEvents(withStart: from, end: to, calendars: nil))
                .filter { !$0.isAllDay && $0.endDate > from && $0.status != .canceled }
                .min { $0.startDate < $1.startDate }
            found = ev.map { AgendaEvent(title: ($0.title ?? trd("Evento")).truncated(80), calendar: $0.calendar.title.truncated(30),
                                         start: $0.startDate.timeIntervalSince1970, end: $0.endDate.timeIntervalSince1970) }
            link = ev.flatMap { MeetingLink.find(in: [$0.url?.absoluteString, $0.location, $0.notes]) }
            if link != nil { found?.joinable = true }
        }
        nextLink = link
        if found != next { next = found; DockStore.shared.changed() }
    }
}

// MARK: - Estadísticas diarias (solo en este Mac; 14 días)

final class StatsService {
    static let shared = StatsService()
    private var days: [DayStats] = []
    private var dirty = false
    private var url: URL { HookIPC.supportDir.appendingPathComponent("stats.json") }
    private let fmt: DateFormatter = { let f = DateFormatter(); f.locale = Locale(identifier: "en_US_POSIX"); f.dateFormat = "yyyy-MM-dd"; return f }()

    private init() {
        if let d = try? Data(contentsOf: url), let l = try? JSONDecoder().decode([DayStats].self, from: d) { days = l }
    }

    private func today(_ f: (inout DayStats) -> Void) {
        let key = fmt.string(from: Date())
        if days.last?.day != key { days.append(DayStats(day: key)); days = Array(days.suffix(14)) }
        f(&days[days.count - 1]); dirty = true
    }

    /// Tiempo entre dos eventos de hook de la misma sesión, atribuido al estado anterior.
    /// Topes: 15 min trabajando y 30 min esperando; un hueco mayor no se cuenta.
    func observe(previous: AgentSession, at t: Double) {
        let delta = t - previous.lastActivity
        guard delta > 0 else { return }
        let working = previous.state == .working && delta <= 900
        let waiting = (previous.state == .permission || previous.state == .waitingInput) && delta <= 1800
        guard working || waiting else { return }
        today { d in
            if let i = d.projects.firstIndex(where: { $0.project == previous.project && $0.agent == previous.agent }) {
                if working { d.projects[i].workingSec += delta } else { d.projects[i].waitingSec += delta }
            } else if d.projects.count < 40 {
                d.projects.append(ProjectStat(project: previous.project, agent: previous.agent, workingSec: working ? delta : 0, waitingSec: waiting ? delta : 0))
            }
        }
    }

    func decision(allowed: Bool) { today { if allowed { $0.approved += 1 } else { $0.denied += 1 } } }
    func resolvedElsewhere() { today { $0.elsewhere += 1 } }
    func focus(minutes: Double) { today { $0.focusMinutes += minutes; $0.focusSessions += 1 } }

    func published() -> [DayStats] {
        today { _ in }
        return days.suffix(7).map { d in
            var d = d
            d.projects = Array(d.projects.sorted { $0.workingSec + $0.waitingSec > $1.workingSec + $1.waitingSec }.prefix(5)).map {
                ProjectStat(project: $0.project, agent: $0.agent, workingSec: $0.workingSec.rounded(), waitingSec: $0.waitingSec.rounded())
            }
            return d
        }
    }

    func persist() {
        guard dirty else { return }
        dirty = false
        try? FileManager.default.createDirectory(at: HookIPC.supportDir, withIntermediateDirectories: true)
        if let d = try? JSONEncoder().encode(days) { try? d.write(to: url, options: .atomic); chmod(url.path, 0o600) }
    }
}
