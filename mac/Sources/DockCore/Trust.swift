import Foundation

/// Permiso temporal del teléfono emparejado. El Mac lo comprueba en cada orden.
public enum TrustPolicy {
    public static let duration: Double = 5 * 86_400
    /// Con menos de un día se avisa en el dock y en el menú del Mac.
    public static let warnWindow: Double = 86_400
    /// Margen para pequeños ajustes del reloj.
    static let clockSlack: Double = 600

    /// false si venció, si nunca se concedió o si el reloj del Mac se atrasó respecto a la autorización
    /// (atrasarlo no puede alargar el permiso).
    public static func isValid(authorizedAt: Double?, until: Double?, now: Double) -> Bool {
        guard let authorizedAt, let until else { return false }
        return now < until && now >= authorizedAt - clockSlack && until - authorizedAt <= duration + 1
    }

    public static func expiry(from now: Double) -> Double { now + duration }
}
