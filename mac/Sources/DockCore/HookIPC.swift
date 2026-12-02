import Foundation

/// IPC local entre `ncidock-hook` (lanzado por Claude Code / Codex) y la app auxiliar.
/// Socket Unix con permisos 0600 en ~/Library/Application Support/NCIDock/hook.sock.
/// Nunca sale de la máquina.
public enum HookIPC {
    public static var supportDir: URL {
        let base = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0]
        return base.appendingPathComponent("NCIDock", isDirectory: true)
    }
    public static var socketPath: String { supportDir.appendingPathComponent("hook.sock").path }

    /// Profundidad máxima. AskUserQuestion llega a 5 niveles (entrada › questions › pregunta › options › opción › texto)
    /// y algunas herramientas MCP a más; se deja margen.
    static let maxDepth = 8

    /// Campos que se reenvían a la app. Se excluyen a propósito: prompt, transcript_path,
    /// last_assistant_message, tool_response (conversación y salidas completas).
    public static let allowedKeys: Set<String> = [
        "session_id", "cwd", "hook_event_name", "tool_name", "tool_input", "tool_use_id",
        "notification_type", "message", "source", "reason", "permission_mode", "turn_id", "model", "effort",
    ]

    public static func filter(_ payload: [String: Any]) -> [String: Any] {
        var out: [String: Any] = [:]
        for (k, v) in payload where allowedKeys.contains(k) { out[k] = clip(v, depth: 0) }
        return out
    }

    /// true si el recorte alteraría la entrada de la herramienta. En ese caso la acción no puede
    /// mostrarse completa y no se permite decidirla desde el dock.
    public static func isClipped(_ v: Any, depth: Int = 0) -> Bool {
        if depth > maxDepth { return true }
        switch v {
        case let s as String: return s.count > 4000
        case let d as [String: Any]: return d.count > 40 || d.values.contains { isClipped($0, depth: depth + 1) }
        case let a as [Any]: return a.count > 40 || a.contains { isClipped($0, depth: depth + 1) }
        default: return false
        }
    }

    /// Recorta cadenas largas y estructuras profundas para acotar memoria y tráfico.
    static func clip(_ v: Any, depth: Int) -> Any {
        if depth > maxDepth { return "…" }
        switch v {
        case let s as String: return s.count > 4000 ? String(s.prefix(4000)) + "…" : s
        case let d as [String: Any]:
            var o: [String: Any] = [:]
            for (k, x) in d.prefix(40) { o[k] = clip(x, depth: depth + 1) }
            return o
        case let a as [Any]: return a.prefix(40).map { clip($0, depth: depth + 1) }
        default: return v
        }
    }
}

/// Conexión POSIX a socket Unix (cliente) con plazos.
public final class UnixSocketClient {
    private var fd: Int32 = -1
    public init?(path: String, connectTimeoutMs: Int = 300) {
        fd = socket(AF_UNIX, SOCK_STREAM, 0)
        guard fd >= 0 else { return nil }
        var addr = sockaddr_un()
        addr.sun_family = sa_family_t(AF_UNIX)
        let bytes = Array(path.utf8)
        guard bytes.count < MemoryLayout.size(ofValue: addr.sun_path) else { close(fd); return nil }
        withUnsafeMutableBytes(of: &addr.sun_path) { buf in
            for (i, b) in bytes.enumerated() { buf[i] = b }
            buf[bytes.count] = 0
        }
        var nosig: Int32 = 1
        setsockopt(fd, SOL_SOCKET, SO_NOSIGPIPE, &nosig, socklen_t(MemoryLayout<Int32>.size))
        setTimeout(ms: connectTimeoutMs)
        let r = withUnsafePointer(to: &addr) {
            $0.withMemoryRebound(to: sockaddr.self, capacity: 1) {
                connect(fd, $0, socklen_t(MemoryLayout<sockaddr_un>.size))
            }
        }
        if r != 0 { close(fd); return nil }
    }

    public func setTimeout(ms: Int) {
        var tv = timeval(tv_sec: ms / 1000, tv_usec: Int32((ms % 1000) * 1000))
        setsockopt(fd, SOL_SOCKET, SO_RCVTIMEO, &tv, socklen_t(MemoryLayout<timeval>.size))
        setsockopt(fd, SOL_SOCKET, SO_SNDTIMEO, &tv, socklen_t(MemoryLayout<timeval>.size))
    }

    public func sendLine(_ data: Data) -> Bool {
        var d = data; d.append(0x0A)
        return d.withUnsafeBytes { p -> Bool in
            var off = 0
            while off < d.count {
                let n = write(fd, p.baseAddress! + off, d.count - off)
                if n <= 0 { return false }
                off += n
            }
            return true
        }
    }

    /// Lee hasta salto de línea o hasta el plazo. nil si caduca o se cierra.
    public func readLine(maxBytes: Int = 65_536) -> Data? {
        var out = Data(); var byte: UInt8 = 0
        while out.count < maxBytes {
            let n = read(fd, &byte, 1)
            if n <= 0 { return nil }
            if byte == 0x0A { return out }
            out.append(byte)
        }
        return out
    }

    deinit { if fd >= 0 { close(fd) } }
}
