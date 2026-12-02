import Foundation
import AppKit
import IOKit.ps
import UserNotifications
import DockCore
import Darwin

// MARK: - Métricas (APIs públicas: Mach host_statistics, sysctl, IOKit Power Sources, libproc)

final class MetricsService {
    static let shared = MetricsService()
    private var prevTicks: (user: UInt64, sys: UInt64, idle: UInt64, nice: UInt64)?
    private var timer: Timer?
    private var interval: TimeInterval = 0

    /// Frecuencia adaptable: 5 s con un dock conectado (10 s con batería), 60 s sin dock.
    func reschedule(peers: Int) {
        let onBattery = DockStore.shared.metrics?.onAC == false
        let want: TimeInterval = peers > 0 ? (onBattery ? 10 : 5) : 60
        guard want != interval else { return }
        interval = want
        timer?.invalidate()
        timer = Timer.scheduledTimer(withTimeInterval: want, repeats: true) { [weak self] _ in self?.sampleNow() }
        timer?.tolerance = want * 0.2
        sampleNow()
    }

    func sampleNow() {
        let cpu = cpuPercent()
        let (memUsed, pressure) = memory()
        let bat = battery()
        let thermal: String = {
            switch ProcessInfo.processInfo.thermalState {
            case .nominal: return "nominal"
            case .fair: return "fair"
            case .serious: return "serious"
            case .critical: return "critical"
            @unknown default: return "nominal"
            }
        }()
        let m = MacMetrics(readAt: now(), batteryPercent: bat.percent, charging: bat.charging, onAC: bat.onAC,
                           cpuPercent: cpu, memoryPressure: pressure, memoryUsedPercent: memUsed, thermal: thermal,
                           uptimeSec: ProcessInfo.processInfo.systemUptime)
        let old = DockStore.shared.metrics
        DockStore.shared.metrics = m
        SystemSampler.shared.sample(cpu: cpu)
        let controlsChanged = Controls.refresh()
        // Cambios mínimos no generan tráfico salvo cada ~30 s (mantener «última lectura» viva).
        // Con un dock conectado cada lectura alimenta las gráficas; sin dock solo se envían cambios.
        if interval <= 10 || controlsChanged || old == nil || abs((old?.cpuPercent ?? 0) - cpu) >= 2 || old?.batteryPercent != m.batteryPercent ||
            old?.charging != m.charging || old?.memoryPressure != pressure || abs((old?.memoryUsedPercent ?? 0) - memUsed) >= 2 ||
            m.readAt - (old?.readAt ?? 0) > 30 || old?.thermal != thermal {
            DockStore.shared.changed()
        }
    }

    private func cpuPercent() -> Double {
        var info = host_cpu_load_info()
        var count = mach_msg_type_number_t(MemoryLayout<host_cpu_load_info>.size / MemoryLayout<integer_t>.size)
        let r = withUnsafeMutablePointer(to: &info) {
            $0.withMemoryRebound(to: integer_t.self, capacity: Int(count)) { host_statistics(mach_host_self(), HOST_CPU_LOAD_INFO, $0, &count) }
        }
        guard r == KERN_SUCCESS else { return 0 }
        let t = (UInt64(info.cpu_ticks.0), UInt64(info.cpu_ticks.1), UInt64(info.cpu_ticks.2), UInt64(info.cpu_ticks.3))
        defer { prevTicks = (t.0, t.1, t.2, t.3) }
        guard let p = prevTicks else { return 0 }
        let user = Double(t.0 &- p.user), sys = Double(t.1 &- p.sys), idle = Double(t.2 &- p.idle), nice = Double(t.3 &- p.nice)
        let total = user + sys + idle + nice
        return total > 0 ? ((user + sys + nice) / total * 100).rounded() : 0
    }

    private func memory() -> (Double, String) {
        var stats = vm_statistics64()
        var count = mach_msg_type_number_t(MemoryLayout<vm_statistics64>.size / MemoryLayout<integer_t>.size)
        let r = withUnsafeMutablePointer(to: &stats) {
            $0.withMemoryRebound(to: integer_t.self, capacity: Int(count)) { host_statistics64(mach_host_self(), HOST_VM_INFO64, $0, &count) }
        }
        let total = Double(ProcessInfo.processInfo.physicalMemory)
        var used = 0.0
        if r == KERN_SUCCESS {
            let page = Double(vm_kernel_page_size)
            let app = Double(stats.internal_page_count) - Double(stats.purgeable_count)
            used = (app + Double(stats.wire_count) + Double(stats.compressor_page_count)) * page
        }
        var level: Int32 = 1
        var size = MemoryLayout<Int32>.size
        sysctlbyname("kern.memorystatus_vm_pressure_level", &level, &size, nil, 0)
        let pressure = level >= 4 ? "critical" : (level == 2 ? "warning" : "normal")
        return (min(100, (used / total * 100).rounded()), pressure)
    }

    private func battery() -> (percent: Int?, charging: Bool?, onAC: Bool?) {
        guard let blob = IOPSCopyPowerSourcesInfo()?.takeRetainedValue(),
              let list = IOPSCopyPowerSourcesList(blob)?.takeRetainedValue() as? [CFTypeRef] else { return (nil, nil, nil) }
        for ps in list {
            guard let d = IOPSGetPowerSourceDescription(blob, ps)?.takeUnretainedValue() as? [String: Any] else { continue }
            if (d[kIOPSTypeKey] as? String) != kIOPSInternalBatteryType { continue }
            let cur = d[kIOPSCurrentCapacityKey] as? Int ?? 0
            let max = d[kIOPSMaxCapacityKey] as? Int ?? 100
            let charging = d[kIOPSIsChargingKey] as? Bool
            let onAC = (d[kIOPSPowerSourceStateKey] as? String) == kIOPSACPowerValue
            return (max > 0 ? Int((Double(cur) / Double(max) * 100).rounded()) : nil, charging, onAC)
        }
        return (nil, nil, nil)
    }

    /// Procesos con mayor consumo. Solo bajo demanda (vista secundaria): dos lecturas separadas 0,6 s.
    func topProcesses(limit: Int = 8) -> [ProcessUsage] {
        func sample() -> [pid_t: (UInt64, UInt64)] {
            var out: [pid_t: (UInt64, UInt64)] = [:]
            let n = proc_listallpids(nil, 0)
            var pids = [pid_t](repeating: 0, count: Int(n) + 32)
            let got = proc_listallpids(&pids, Int32(pids.count * MemoryLayout<pid_t>.size))
            for pid in pids.prefix(Int(got)) where pid > 0 {
                var ri = rusage_info_v2()
                let r = withUnsafeMutablePointer(to: &ri) {
                    $0.withMemoryRebound(to: rusage_info_t?.self, capacity: 1) { proc_pid_rusage(pid, RUSAGE_INFO_V2, $0) }
                }
                if r == 0 { out[pid] = (ri.ri_user_time + ri.ri_system_time, ri.ri_phys_footprint) }
            }
            return out
        }
        var tb = mach_timebase_info_data_t(); mach_timebase_info(&tb)
        let a = sample()
        usleep(600_000)
        let b = sample()
        var rows: [ProcessUsage] = []
        for (pid, v) in b {
            guard let old = a[pid] else { continue }
            let ns = Double(v.0 &- old.0) * Double(tb.numer) / Double(tb.denom)
            let cpu = ns / 600_000_000 * 100
            var buf = [CChar](repeating: 0, count: 1024)
            proc_name(pid, &buf, UInt32(buf.count))
            let name = String(cString: buf)
            if name.isEmpty { continue }
            rows.append(ProcessUsage(name: name, cpuPercent: (cpu * 10).rounded() / 10, memoryMB: (Double(v.1) / 1_048_576).rounded()))
        }
        // Agrupa procesos auxiliares del mismo nombre (p. ej. «Google Chrome Helper»).
        var grouped: [String: ProcessUsage] = [:]
        for r in rows {
            let key = r.name.replacingOccurrences(of: " Helper (Renderer)", with: "").replacingOccurrences(of: " Helper (GPU)", with: "").replacingOccurrences(of: " Helper", with: "")
            var g = grouped[key] ?? ProcessUsage(name: key, cpuPercent: 0, memoryMB: 0)
            g.cpuPercent += r.cpuPercent; g.memoryMB += r.memoryMB
            grouped[key] = g
        }
        return grouped.values.sorted { $0.cpuPercent == $1.cpuPercent ? $0.memoryMB > $1.memoryMB : $0.cpuPercent > $1.cpuPercent }
            .prefix(limit).map { ProcessUsage(name: $0.name, cpuPercent: ($0.cpuPercent * 10).rounded() / 10, memoryMB: $0.memoryMB) }
    }
}

// MARK: - Multimedia (Música mediante AppleScript público; requiere permiso de Automatización)

final class MediaService {
    static let shared = MediaService()
    private var timer: Timer?
    private(set) var lastError: String?
    private(set) var spotifyInstalled = false

    func start() {
        spotifyInstalled = NSWorkspace.shared.urlForApplication(withBundleIdentifier: "com.spotify.client") != nil
        // Reacciona a los avisos distribuidos que publican Música y Spotify al cambiar de pista.
        let dnc = DistributedNotificationCenter.default()
        dnc.addObserver(forName: Notification.Name("com.apple.Music.playerInfo"), object: nil, queue: .main) { [weak self] _ in self?.refresh() }
        dnc.addObserver(forName: Notification.Name("com.spotify.client.PlaybackStateChanged"), object: nil, queue: .main) { [weak self] _ in self?.refresh() }
        timer = Timer.scheduledTimer(withTimeInterval: 20, repeats: true) { [weak self] _ in self?.refresh() }
        refresh()
    }

    private func running(_ bundle: String) -> Bool {
        !NSRunningApplication.runningApplications(withBundleIdentifier: bundle).isEmpty
    }

    /// Solo consulta una app si ya está abierta (AppleScript la abriría si no).
    func refresh() {
        guard Prefs.mediaEnabled else { setMedia(nil); return }
        var result: MediaState?
        if running("com.apple.Music") { result = query(app: "Music", source: trd("Música")) }
        if (result == nil || result?.playing == false), spotifyInstalled, running("com.spotify.client"),
           let s = query(app: "Spotify", source: "Spotify"), s.playing || result == nil { result = s }
        setMedia(result)
    }

    private func setMedia(_ m: MediaState?) {
        let old = DockStore.shared.media
        if old?.title != m?.title || old?.playing != m?.playing || old?.source != m?.source || (old == nil) != (m == nil) {
            DockStore.shared.media = m
            DockStore.shared.changed()
        }
    }

    private func query(app: String, source: String) -> MediaState? {
        let script = """
        tell application "\(app)"
            set st to (player state as text)
            if st is "stopped" then return "stopped"
            set t to name of current track
            set a to artist of current track
            return st & "\\n" & t & "\\n" & a
        end tell
        """
        var err: NSDictionary?
        guard let out = NSAppleScript(source: script)?.executeAndReturnError(&err).stringValue else {
            if let err { lastError = (err[NSAppleScript.errorNumber] as? Int).map { $0 == -1743 ? "denied" : "error \($0)" } ?? "error" }
            return nil
        }
        lastError = nil
        if out == "stopped" { return nil }
        let parts = out.components(separatedBy: "\n")
        guard parts.count >= 3 else { return nil }
        return MediaState(source: source, playing: parts[0] == "playing", title: parts[1].truncated(120),
                          artist: parts[2].truncated(120), canControl: true, readAt: now())
    }

    func playPause() {
        guard Prefs.mediaEnabled, let m = DockStore.shared.media else { return }
        let app = m.source == "Spotify" ? "Spotify" : "Music"
        var err: NSDictionary?
        NSAppleScript(source: "tell application \"\(app)\" to playpause")?.executeAndReturnError(&err)
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) { self.refresh() }
    }
}

// MARK: - Temporizadores compartidos (persistentes, con hora de vencimiento absoluta)

final class TimerService {
    static let shared = TimerService()
    private(set) var timers: [DockTimer] = []
    private var tick: Timer?
    private var url: URL { HookIPC.supportDir.appendingPathComponent("timers.json") }

    func start() {
        if let d = try? Data(contentsOf: url), let t = try? JSONDecoder().decode([DockTimer].self, from: d) { timers = t }
        tick = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] _ in self?.check() }
        tick?.tolerance = 0.3
        check() // vencidos durante reposo o reinicio
        UNUserNotificationCenter.current().requestAuthorization(options: [.alert, .sound]) { _, _ in }
    }

    private func save() {
        try? FileManager.default.createDirectory(at: HookIPC.supportDir, withIntermediateDirectories: true)
        if let d = try? JSONEncoder().encode(timers) { try? d.write(to: url, options: .atomic) }
    }

    private func check() {
        let t = now()
        var dirty = false
        var following: DockTimer?
        for i in timers.indices where timers[i].state == .running {
            if let end = timers[i].endsAt, end <= t {
                timers[i].state = .finished; timers[i].remainingSec = 0; timers[i].updatedAt = t
                dirty = true
                if timers[i].alertOn != "dock" { alertOnMac(timers[i], late: t - end) }
                if timers[i].phase == "focus" || (timers[i].phase == nil && timers[i].label == "Enfoque") {
                    StatsService.shared.focus(minutes: timers[i].durationSec / 60)
                }
                // Pomodoro: encadena la fase siguiente. Si venció hace rato (reposo largo), el ciclo se detiene.
                if t - end < 600 { following = nextPhase(after: timers[i]) }
            }
        }
        if let following { timers.removeAll { $0.state == .finished || $0.state == .cancelled }; timers.append(following) }
        // Limpia terminados/cancelados tras 10 minutos.
        let before = timers.count
        timers.removeAll { ($0.state == .finished || $0.state == .cancelled) && t - $0.updatedAt > 600 }
        if dirty || before != timers.count { save(); DockStore.shared.changed() }
    }

    private func alertOnMac(_ timer: DockTimer, late: Double) {
        let c = UNMutableNotificationContent()
        c.title = tr("Temporizador: {0}", tr(timer.label))
        c.body = late > 60 ? tr("Venció hace {0} min (el Mac estaba en reposo).", Int(late / 60)) : tr("Tiempo cumplido.")
        c.sound = .default
        UNUserNotificationCenter.current().add(UNNotificationRequest(identifier: timer.id, content: c, trigger: nil))
        if late < 60 { NSSound(named: "Glass")?.play() }
    }

    static let pomodoroCycles = 4

    private func phaseTimer(_ phase: String, cycle: Int, minutes: Double, alertOn: String, origin: String) -> DockTimer {
        let t = now()
        var d = DockTimer(id: UUID().uuidString, label: phase == "focus" ? trMark("Enfoque") : trMark("Descanso"), durationSec: minutes * 60, state: .running,
                          endsAt: t + minutes * 60, remainingSec: minutes * 60, alertOn: alertOn, origin: origin, updatedAt: t)
        d.phase = phase; d.cycle = cycle; d.cycles = Self.pomodoroCycles
        return d
    }

    private func nextPhase(after d: DockTimer) -> DockTimer? {
        guard let phase = d.phase, let cycle = d.cycle, let total = d.cycles else { return nil }
        if phase == "focus" { return phaseTimer("break", cycle: cycle, minutes: cycle >= total ? 15 : 5, alertOn: d.alertOn, origin: d.origin) }
        return cycle >= total ? nil : phaseTimer("focus", cycle: cycle + 1, minutes: 25, alertOn: d.alertOn, origin: d.origin)
    }

    /// Acciones permitidas: start | pomodoro | pause | resume | cancel. Cualquier otra se ignora.
    func command(action: String, id: String?, minutes: Double?, label: String?, alertOn: String?, origin: String) {
        let t = now()
        switch action {
        case "pomodoro":
            let alert = ["dock", "mac", "both"].contains(alertOn ?? "") ? alertOn! : "dock"
            timers.removeAll()
            timers.append(phaseTimer("focus", cycle: 1, minutes: 25, alertOn: alert, origin: origin))
        case "start":
            guard let m = minutes, m > 0, m <= 24 * 60 else { return }
            let alert = ["dock", "mac", "both"].contains(alertOn ?? "") ? alertOn! : "dock"
            let timer = DockTimer(id: UUID().uuidString, label: (label?.isEmpty == false ? label! : trMark("Temporizador")).truncated(40),
                                  durationSec: m * 60, state: .running, endsAt: t + m * 60, remainingSec: m * 60,
                                  alertOn: alert, origin: origin, updatedAt: t)
            timers.removeAll { $0.state == .finished || $0.state == .cancelled }
            timers.append(timer)
            if timers.count > 4 { timers.removeFirst(timers.count - 4) }
        case "pause":
            guard let i = index(id), timers[i].state == .running, let end = timers[i].endsAt else { return }
            timers[i].remainingSec = max(0, end - t); timers[i].endsAt = nil; timers[i].state = .paused; timers[i].updatedAt = t
        case "resume":
            guard let i = index(id), timers[i].state == .paused else { return }
            timers[i].endsAt = t + timers[i].remainingSec; timers[i].state = .running; timers[i].updatedAt = t
        case "cancel":
            guard let i = index(id) else { return }
            timers[i].state = .cancelled; timers[i].endsAt = nil; timers[i].updatedAt = t
        default:
            return
        }
        save()
        Log.info("timer \(action) origin=\(origin)")
        DockStore.shared.changed()
    }

    private func index(_ id: String?) -> Int? {
        if let id { return timers.firstIndex { $0.id == id } }
        return timers.lastIndex { $0.state == .running || $0.state == .paused }
    }
}

// MARK: - Estado de integraciones (lo que se muestra en Ajustes del dock y en el menú)

enum Integrations {
    private static var hookCache: (at: Double, status: HookInstaller.Status)?
    /// Leer los archivos de configuración en cada instantánea era trabajo repetido: se recuerda 30 s.
    private static func hookStatus() -> HookInstaller.Status {
        if let c = hookCache, now() - c.at < 30 { return c.status }
        let s = HookInstaller.status(); hookCache = (now(), s); return s
    }

    static func current(forDock: Bool = true) -> [Integration] {
        // El menú del Mac y el teléfono pueden estar en idiomas distintos.
        let say: (String) -> String = { forDock ? trd($0) : tr($0) }
        var out: [Integration] = []
        let hooks = hookStatus()
        let lastClaude = AgentHub.shared.lastEventAt[.claude]
        let lastCodex = AgentHub.shared.lastEventAt[.codex]
        out.append(Integration(id: "claude", name: "Claude Code", status: hooks.claude ? "connected" : "needsSetup",
                               note: hooks.claude ? (lastClaude == nil ? say(trMark("Hooks instalados; aún sin eventos")) : say(trMark("Hooks oficiales activos"))) : say(trMark("Instala los hooks desde el menú del Mac"))))
        out.append(Integration(id: "codex", name: "Codex", status: hooks.codex ? "connected" : "needsSetup",
                               note: hooks.codex ? (lastCodex == nil ? say(trMark("Hooks instalados; confírmalos en Codex › Ajustes › Hooks")) : say(trMark("Hooks oficiales activos"))) : say(trMark("Instala los hooks desde el menú del Mac"))))
        out.append(Integration(id: "metrics", name: say(trMark("Estado del Mac")), status: "connected", note: say(trMark("Batería, CPU, memoria (APIs públicas)"))))
        let mediaStatus: String
        if !Prefs.mediaEnabled { mediaStatus = "needsSetup" }
        else if MediaService.shared.lastError == "denied" { mediaStatus = "denied" }
        else { mediaStatus = "connected" }
        out.append(Integration(id: "music", name: say(trMark("Música (Apple)")), status: mediaStatus,
                               note: mediaStatus == "denied" ? say(trMark("Permiso de Automatización denegado en Ajustes del Sistema")) : say(trMark("Título, artista y reproducir/pausar"))))
        out.append(Integration(id: "spotify", name: "Spotify", status: MediaService.shared.spotifyInstalled ? mediaStatus : "unavailable",
                               note: MediaService.shared.spotifyInstalled ? say(trMark("AppleScript de Spotify")) : say(trMark("No instalado en este Mac"))))
        out.append(Integration(id: "browser", name: say(trMark("Audio del navegador")), status: "unavailable",
                               note: say(trMark("macOS no ofrece API pública para leerlo"))))
        out.append(Integration(id: "timer", name: say(trMark("Temporizador compartido")), status: "connected", note: say(trMark("Dock y Mac; Siri mediante Atajos"))))
        out.append(Integration(id: "clock", name: say(trMark("Temporizadores de Reloj")), status: "unavailable",
                               note: say(trMark("Reloj no expone API pública: no se sincronizan"))))
        return out
    }
}
