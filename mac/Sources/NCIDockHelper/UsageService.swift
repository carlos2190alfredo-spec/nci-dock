import Foundation
import DockCore

/// Límites de suscripción en tiempo casi real, solo con interfaces propias de cada herramienta y su sesión iniciada:
///  - Claude: `claude -p "/usage"` (comando local: sin llamada al modelo ni coste), con los hooks desactivados.
///  - Codex: `account/rateLimits/read` del app-server (protocolo experimental).
/// NCI Dock no lee ni guarda credenciales.
final class UsageService {
    static let shared = UsageService()
    private(set) var claude: ProviderUsage?
    private(set) var codex: ProviderUsage?
    private let queue = DispatchQueue(label: "ncidock.usage", qos: .utility)
    private var busy = false
    private var lastRun = 0.0
    private var timer: Timer?
    private var pendingSoon: DispatchWorkItem?
    var hasDock: () -> Bool = { false }

    var published: [ProviderUsage] { [claude, codex].compactMap { $0 } }

    func start() {
        timer = Timer.scheduledTimer(withTimeInterval: 15, repeats: true) { [weak self] _ in
            guard let self, self.hasDock(), now() - self.lastRun >= 60 else { return }
            self.refresh()
        }
        timer?.tolerance = 3
    }

    /// Tras terminar un turno los porcentajes cambian: se vuelve a leer pronto (nunca más de una vez cada 20 s).
    func refreshSoon() {
        guard hasDock() else { return }
        pendingSoon?.cancel()
        let w = DispatchWorkItem { [weak self] in self?.refresh() }
        pendingSoon = w
        DispatchQueue.main.asyncAfter(deadline: .now() + max(4, 20 - (now() - lastRun)), execute: w)
    }

    func refreshIfStale() { if now() - lastRun > 45 { refresh() } }

    func refresh() {
        guard !busy else { return }
        busy = true; lastRun = now()
        queue.async {
            let group = DispatchGroup()
            var c: ProviderUsage?, x: ProviderUsage?
            group.enter(); DispatchQueue.global(qos: .utility).async { c = Self.readClaude(); group.leave() }
            group.enter(); DispatchQueue.global(qos: .utility).async { x = Self.readCodex(); group.leave() }
            group.wait()
            DispatchQueue.main.async {
                // Una lectura fallida conserva los últimos datos con su hora y añade el motivo.
                self.claude = Self.merge(self.claude, c)
                self.codex = Self.merge(self.codex, x)
                self.busy = false
                DockStore.shared.changed()
            }
        }
    }

    private static func merge(_ old: ProviderUsage?, _ new: ProviderUsage?) -> ProviderUsage? {
        guard let new else { return old }
        if new.windows.isEmpty, var o = old, !o.windows.isEmpty { o.error = new.error; return o }
        return new
    }

    static var claudeBinary: String? {
        let root = NSHomeDirectory() + "/Library/Application Support/Claude/claude-code"
        let fm = FileManager.default
        let versions = ((try? fm.contentsOfDirectory(atPath: root)) ?? []).sorted { $0.compare($1, options: .numeric) == .orderedDescending }
        for v in versions {
            for sub in (try? fm.contentsOfDirectory(atPath: "\(root)/\(v)")) ?? [] {
                let p = "\(root)/\(v)/\(sub)/claude.app/Contents/MacOS/claude"
                if fm.isExecutableFile(atPath: p) { return p }
            }
        }
        return nil
    }

    private static func readClaude() -> ProviderUsage {
        func fail(_ m: String) -> ProviderUsage { ProviderUsage(provider: "claude", windows: [], readAt: now(), error: m) }
        guard let bin = claudeBinary else { return fail(trd("No encontré Claude Code en este Mac")) }
        let dir = HookIPC.supportDir.appendingPathComponent("usage-probe", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let p = Process(), pipe = Pipe()
        p.executableURL = URL(fileURLWithPath: bin)
        p.arguments = ["-p", "/usage", "--output-format", "json", "--settings", "{\"disableAllHooks\":true}", "--no-session-persistence", "--strict-mcp-config"]
        p.currentDirectoryURL = dir
        p.standardOutput = pipe; p.standardError = FileHandle.nullDevice; p.standardInput = FileHandle.nullDevice
        guard (try? p.run()) != nil else { return fail(trd("No se pudo ejecutar Claude Code")) }
        let kill = DispatchWorkItem { if p.isRunning { p.terminate() } }
        DispatchQueue.global().asyncAfter(deadline: .now() + 25, execute: kill)
        let data = pipe.fileHandleForReading.readDataToEndOfFile()
        p.waitUntilExit(); kill.cancel()
        guard let o = try? JSONSerialization.jsonObject(with: data) as? [String: Any], let text = o["result"] as? String else { return fail(trd("Claude no respondió a /usage")) }
        let windows = UsageParser.claude(text)
        return windows.isEmpty ? fail(trd("Inicia sesión: abre «Iniciar sesion Claude.command»")) : ProviderUsage(provider: "claude", windows: windows, readAt: now())
    }

    private static func readCodex() -> ProviderUsage {
        func fail(_ m: String) -> ProviderUsage { ProviderUsage(provider: "codex", windows: [], readAt: now(), error: m) }
        let bin = "/Applications/ChatGPT.app/Contents/Resources/codex-cli/CodexCLI.app/Contents/MacOS/codex"
        guard FileManager.default.isExecutableFile(atPath: bin) else { return fail(trd("No encontré Codex en este Mac")) }
        let p = Process(), input = Pipe(), output = Pipe()
        p.executableURL = URL(fileURLWithPath: bin); p.arguments = ["app-server"]
        p.standardInput = input; p.standardOutput = output; p.standardError = FileHandle.nullDevice
        guard (try? p.run()) != nil else { return fail(trd("No se pudo ejecutar Codex")) }
        let kill = DispatchWorkItem { if p.isRunning { p.terminate() } }
        DispatchQueue.global().asyncAfter(deadline: .now() + 20, execute: kill)
        defer { kill.cancel(); if p.isRunning { p.terminate() } }
        func send(_ o: [String: Any]) {
            guard var d = try? JSONSerialization.data(withJSONObject: o) else { return }
            d.append(0x0A); try? input.fileHandleForWriting.write(contentsOf: d)
        }
        var buffer = Data()
        func reply(_ id: Int) -> [String: Any]? {
            while true {
                while let nl = buffer.firstIndex(of: 0x0A) {
                    let line = buffer.subdata(in: buffer.startIndex..<nl)
                    buffer.removeSubrange(buffer.startIndex...nl)
                    if let o = try? JSONSerialization.jsonObject(with: line) as? [String: Any], (o["id"] as? Int) == id { return o }
                }
                let chunk = output.fileHandleForReading.availableData
                if chunk.isEmpty { return nil }
                buffer.append(chunk)
                if buffer.count > 2_000_000 { return nil }
            }
        }
        send(["id": 1, "method": "initialize", "params": ["clientInfo": ["name": "nci-dock", "title": "NCI Dock", "version": "0.4"]]])
        guard reply(1)?["result"] != nil else { return fail(trd("Codex no respondió")) }
        send(["method": "initialized"])
        send(["id": 2, "method": "account/rateLimits/read"])
        guard let result = reply(2)?["result"] as? [String: Any] else { return fail(trd("Inicia sesión en Codex para ver los límites")) }
        let windows = UsageParser.codex(result)
        let plan = (result["rateLimits"] as? [String: Any])?["planType"] as? String
        return windows.isEmpty ? fail(trd("Codex no informó límites")) : ProviderUsage(provider: "codex", windows: windows, readAt: now(), plan: plan)
    }
}
