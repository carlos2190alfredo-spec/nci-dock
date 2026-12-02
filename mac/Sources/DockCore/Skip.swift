import Foundation

public struct SkipAction: Codable, Equatable {
    public var kind: String     // ad | intro | recap | credits | next
    public var label: String
    public init(kind: String, label: String) { self.kind = kind; self.label = label }
}

/// Reconoce los botones de «saltar» de YouTube y Netflix. Coincidencias exactas o por la clase propia del
/// reproductor, para no confundirlos con otros botones de una página (p. ej. «Skip navigation»).
public enum SkipMatcher {
    public static let labels = ["ad": trMark("Saltar anuncio"), "intro": trMark("Saltar intro"), "recap": trMark("Saltar resumen"), "credits": trMark("Saltar créditos"), "next": trMark("Siguiente episodio")]
    /// Orden de preferencia cuando hay varios.
    public static let order = ["ad", "recap", "intro", "credits", "next"]

    private static let exact: [String: [String]] = [
        "ad": ["skip ad", "skip ads", "saltar anuncio", "saltar anuncios", "omitir anuncio", "omitir anuncios", "saltar el anuncio", "omitir el anuncio"],
        "intro": ["skip intro", "saltar intro", "omitir intro", "saltar la intro", "omitir la intro", "saltar introducción", "omitir introducción", "saltar la introducción", "omitir la introducción"],
        "recap": ["skip recap", "saltar resumen", "omitir resumen", "saltar el resumen", "omitir el resumen", "skip the recap"],
        "credits": ["skip credits", "saltar créditos", "omitir créditos", "saltar los créditos", "omitir los créditos"],
        "next": ["next episode", "siguiente episodio", "próximo episodio", "ver siguiente episodio", "siguiente capítulo"],
    ]

    public static func kind(texts: [String], domClasses: [String]) -> String? {
        // Botón de saltar anuncio de YouTube: su texto puede ser solo «Saltar», así que manda su clase.
        if domClasses.contains(where: { $0.hasPrefix("ytp-skip-ad-button") || $0.hasPrefix("ytp-ad-skip-button") }) { return "ad" }
        for t in texts {
            let n = t.lowercased().trimmingCharacters(in: CharacterSet.whitespacesAndNewlines.union(CharacterSet(charactersIn: "▶⏭›»|.")))
            if n.isEmpty { continue }
            for k in order where exact[k]!.contains(n) { return k }
        }
        return nil
    }
}
