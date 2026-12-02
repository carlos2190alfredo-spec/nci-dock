import Foundation

/// Actualizaciones: mismo `update.json` que usa el teléfono. Lógica pura, sin red.
public struct UpdateInfo: Equatable {
    public var version: String
    public var notes: String
    public var url: String
    public var sha256: String
    public init(version: String, notes: String, url: String, sha256: String) { self.version = version; self.notes = notes; self.url = url; self.sha256 = sha256 }
}

public enum UpdateCheck {
    /// Devuelve la entrada «mac», o nil si el archivo no tiene la forma esperada o apunta fuera de la publicación.
    public static func parse(_ data: Data, manifestURL: String, lang: String, allowInsecure: Bool = false) -> UpdateInfo? {
        guard let root = try? JSONSerialization.jsonObject(with: data) as? [String: Any], (root["schema"] as? Int ?? 1) == 1,
              let version = root["version"] as? String, version.range(of: #"^\d+(\.\d+){1,3}$"#, options: .regularExpression) != nil,
              let mac = root["mac"] as? [String: Any], let url = mac["url"] as? String, let sha = (mac["sha256"] as? String)?.lowercased(),
              sha.range(of: #"^[0-9a-f]{64}$"#, options: .regularExpression) != nil,
              allowedDownload(manifestURL: manifestURL, url: url, allowInsecure: allowInsecure) else { return nil }
        let notes = root["notes"] as? [String: String]
        return UpdateInfo(version: version, notes: String((notes?[lang] ?? notes?["en"] ?? notes?["es"] ?? "").prefix(600)), url: url, sha256: sha)
    }

    /// «0.8.0» es más nuevo que «0.7.10». Compara número a número; lo que sigue a «-» se ignora.
    public static func isNewer(_ candidate: String, than current: String) -> Bool {
        func parts(_ v: String) -> [Int] { (v.split(separator: "-").first.map(String.init) ?? v).split(separator: ".").map { Int($0) ?? 0 } }
        let a = parts(candidate), b = parts(current)
        for i in 0..<max(a.count, b.count) {
            let x = i < a.count ? a[i] : 0, y = i < b.count ? b[i] : 0
            if x != y { return x > y }
        }
        return false
    }

    /// Solo HTTPS (HTTP únicamente para pruebas locales) y dentro de la misma publicación.
    public static func allowedDownload(manifestURL: String, url: String, allowInsecure: Bool) -> Bool {
        guard url.hasPrefix("https://") || (allowInsecure && url.hasPrefix("http://")) else { return false }
        let base: String
        if let r = manifestURL.range(of: "/releases/") { base = String(manifestURL[..<r.lowerBound]) + "/releases/" }
        else { base = (manifestURL.split(separator: "/", omittingEmptySubsequences: false).dropLast().joined(separator: "/")) + "/" }
        return url.hasPrefix(base) && !url.contains("..")
    }

    /// El servidor local de pruebas solo se admite en este equipo.
    public static func isLoopback(_ url: String) -> Bool {
        guard let h = URL(string: url)?.host else { return false }
        return h == "127.0.0.1" || h == "localhost" || h == "::1"
    }
}
