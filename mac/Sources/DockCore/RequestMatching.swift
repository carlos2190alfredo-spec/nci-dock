import Foundation

/// Decide qué permiso pendiente quedó resuelto cuando una herramienta termina de ejecutarse.
public enum RequestMatching {
    /// Herramientas cuya entrada cambia al aprobarlas (se le añaden las respuestas o el plan final):
    /// en ellas la huella de la entrada no coincide y hay que reconocerlas por nombre.
    static let mutableInput: Set<String> = ["ExitPlanMode", "AskUserQuestion", "request_user_input"]

    /// Nunca se resuelve un permiso solo porque terminó OTRA orden de la misma herramienta: con varias en
    /// paralelo eso retiraba del dock una solicitud que seguía esperando. Ante la duda se deja pendiente;
    /// el fin del turno la cierra.
    public static func resolved(by tool: String?, exactId: String, pending: [PendingRequest]) -> String? {
        let permissions = pending.filter { $0.status == .pending }
        if permissions.contains(where: { $0.id == exactId }) { return exactId }
        return permissions
            .filter { r in
                guard r.kind == .permission else { return false }
                // Una tarjeta creada solo por un aviso (sin herramienta) no se puede comparar: espera al fin del turno.
                return r.toolName == tool && mutableInput.contains(tool ?? "")
            }
            .min { $0.createdAt < $1.createdAt }?.id
    }
}
