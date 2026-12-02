import Foundation

/// Idiomas, con el mismo catálogo que el teléfono (`i18n/lang/<código>.json`): el texto en español es la
/// clave. Hay dos idiomas activos: el del Mac (menús y ventanas) y el del teléfono (lo que viaja al dock).
public final class I18n {
    public static let shared = I18n()
    public static let source = "es"
    public static let fallback = "en"

    private let lock = NSLock()
    private var catalogs: [String: [String: String]] = [:]
    private var mac = I18n.source
    private var dock: String?

    /// `chosen` vacío = automático. Idioma del equipo si existe; si no, inglés; si no, español.
    public static func resolve(chosen: String, system: String, available: Set<String>) -> String {
        [chosen, String(system.prefix(2)).lowercased(), fallback].first { $0 == source || available.contains($0) } ?? source
    }

    public static func format(_ template: String, _ args: [Any]) -> String {
        guard !args.isEmpty else { return template }
        // Una sola pasada: un dato que contenga «{1}» no se vuelve a sustituir.
        var out = "", rest = Substring(template)
        while let open = rest.firstIndex(of: "{") {
            out += rest[..<open]
            let tail = rest[open...]
            if tail.count >= 3, let n = tail.dropFirst().first?.wholeNumberValue, tail.dropFirst(2).first == "}", n < args.count {
                out += "\(args[n])"
                rest = tail.dropFirst(3)
            } else {
                out += "{"
                rest = tail.dropFirst()
            }
        }
        return out + rest
    }

    /// Carga los catálogos de una carpeta. Un archivo mal escrito se ignora.
    public func load(directory: URL) {
        var found: [String: [String: String]] = [:]
        for url in (try? FileManager.default.contentsOfDirectory(at: directory, includingPropertiesForKeys: nil)) ?? [] where url.pathExtension == "json" {
            if let data = try? Data(contentsOf: url), let table = (try? JSONSerialization.jsonObject(with: data)) as? [String: String] {
                found[url.deletingPathExtension().lastPathComponent] = table
            }
        }
        lock.lock(); catalogs = found; lock.unlock()
    }

    /// Código y nombre de cada idioma disponible.
    public var choices: [(code: String, name: String)] {
        lock.lock(); defer { lock.unlock() }
        return [(I18n.source, "Español")] + catalogs.map { (code: $0.key, name: $0.value["_name"] ?? $0.key) }.sorted { $0.name < $1.name }
    }

    public func selectMac(chosen: String, system: String = Locale.preferredLanguages.first ?? "en") {
        lock.lock(); defer { lock.unlock() }
        mac = I18n.resolve(chosen: chosen, system: system, available: Set(catalogs.keys))
    }

    /// Idioma que informó el teléfono; `nil` o desconocido = el del Mac.
    public func selectDock(_ code: String?) {
        lock.lock(); defer { lock.unlock() }
        dock = code.flatMap { $0 == I18n.source || catalogs[$0] != nil ? $0 : nil }
    }

    public var macCode: String { lock.lock(); defer { lock.unlock() }; return mac }

    func text(_ source: String, forDock: Bool) -> String {
        lock.lock(); defer { lock.unlock() }
        return catalogs[forDock ? (dock ?? mac) : mac]?[source] ?? source
    }
}

/// Texto para menús y ventanas del Mac. Los datos van como {0}, {1}…
public func tr(_ source: String, _ args: Any...) -> String { I18n.format(I18n.shared.text(source, forDock: false), args) }
/// Texto que se mostrará en el teléfono, en su idioma.
public func trd(_ source: String, _ args: Any...) -> String { I18n.format(I18n.shared.text(source, forDock: true), args) }
/// Marca un texto que se traduce más tarde (listas fijas o textos que traduce el teléfono).
public func trMark(_ source: String) -> String { source }
