import AppKit
import LocalAuthentication
import DockCore

/// Autorización del propietario del Mac. La contraseña o Touch ID se introducen en la ventana del sistema:
/// NCI Dock solo recibe «sí» o «no».
enum OwnerAuth {
    static func confirm(_ reason: String, done: @escaping (Bool) -> Void) {
        let ctx = LAContext()
        var err: NSError?
        guard ctx.canEvaluatePolicy(.deviceOwnerAuthentication, error: &err) else {
            Log.info("owner auth unavailable code=\(err?.code ?? 0)")
            return DispatchQueue.main.async { done(false) } // sin forma de comprobar al propietario no se autoriza
        }
        NSApp.activate(ignoringOtherApps: true)
        ctx.evaluatePolicy(.deviceOwnerAuthentication, localizedReason: reason) { ok, _ in
            DispatchQueue.main.async { done(ok) }
        }
    }
}

final class TrustRenewal {
    static let shared = TrustRenewal()
    private var asking = false
    private var lastPrompt = 0.0

    /// Renueva 5 días tras comprobar al propietario.
    func renew(_ id: String) {
        guard !asking, let d = DeviceRegistry.shared.devices[id] else { return }
        asking = true
        OwnerAuth.confirm(tr("permitir que «{0}» siga conectado a este Mac durante 5 días", d.name)) { ok in
            self.asking = false
            guard ok else { Log.info("trust renewal cancelled"); return }
            DeviceRegistry.shared.authorize(id)
            DockStore.shared.changed()
        }
    }

    /// Un teléfono autenticado se conectó con el permiso vencido: aparece la ventana del sistema para renovarlo
    /// (como mucho cada 10 min y nunca con la pantalla bloqueada). No usa un diálogo modal propio, que detendría
    /// los avisos de los agentes mientras estuviera abierto.
    func offer(_ id: String) {
        guard !asking, !RemoteControl.screenLocked, now() - lastPrompt > 600, DeviceRegistry.shared.devices[id] != nil else { return }
        lastPrompt = now()
        renew(id)
    }
}
