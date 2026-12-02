import Foundation
import AppKit
import CryptoKit
import DockCore

/// Busca versiones nuevas y descarga el .zip verificado en Descargas. Nunca instala ni reemplaza la app:
/// la persona lo hace con sus propias manos (la app no está firmada por Apple y un reemplazo automático
/// reiniciaría los permisos de macOS). Solo se usa desde la cola principal.
final class Updater {
    static let shared = Updater()

    enum State: Equatable {
        case idle, checking, upToDate, available(UpdateInfo), downloading(UpdateInfo), downloaded(UpdateInfo, URL), failed(String)
    }
    private(set) var state: State = .idle { didSet { if state != oldValue { DockStore.shared.changed() } } }
    private var timer: Timer?

    /// Dirección del update.json: la fija el paquete de versión (Info.plist). Para pruebas locales se puede
    /// sustituir con `defaults write com.nciautomation.dock.helper updateURL http://127.0.0.1:8765/update.json`.
    /// Solo para la prueba por terminal (`--update-selftest`): no se guarda en ningún sitio.
    var overrideURL: String?
    var headless = false
    var manifestURL: String {
        if let o = overrideURL { return o }
        if let o = UserDefaults.standard.string(forKey: "updateURL"), UpdateCheck.isLoopback(o) || o.hasPrefix("https://") { return o }
        return (Bundle.main.object(forInfoDictionaryKey: "NCIUpdateURL") as? String) ?? ""
    }
    var configured: Bool { !manifestURL.isEmpty }
    private var insecureOK: Bool { UpdateCheck.isLoopback(manifestURL) }
    private var current: String { (Bundle.main.infoDictionary?["CFBundleShortVersionString"] as? String) ?? "0" }

    var newer: UpdateInfo? {
        switch state { case .available(let i), .downloading(let i), .downloaded(let i, _): return i; default: return nil }
    }

    func start() {
        guard configured else { return }
        DispatchQueue.main.asyncAfter(deadline: .now() + 25) { [weak self] in
            if Prefs.updateChecks { self?.check() }
            self?.timer = Timer.scheduledTimer(withTimeInterval: 12 * 3600, repeats: true) { _ in if Prefs.updateChecks { Updater.shared.check() } }
        }
    }

    func check() {
        guard configured, let url = URL(string: manifestURL) else { return }
        if case .checking = state { return }
        if case .downloading = state { return }
        let before = state
        state = .checking
        var req = URLRequest(url: url, timeoutInterval: 15)
        req.setValue("NCIDock/\(current)", forHTTPHeaderField: "User-Agent")
        URLSession.shared.dataTask(with: req) { [weak self] data, resp, err in
            DispatchQueue.main.async {
                guard let self else { return }
                guard err == nil, (resp as? HTTPURLResponse)?.statusCode == 200, let data, data.count < 64 * 1024 else {
                    self.state = .failed(tr("No se pudo comprobar la actualización")); Log.info("update check failed"); return
                }
                if let info = UpdateCheck.parse(data, manifestURL: self.manifestURL, lang: I18n.shared.macCode, allowInsecure: self.insecureOK),
                   UpdateCheck.isNewer(info.version, than: self.current) {
                    if case .downloaded(let i, _) = before, i == info { self.state = before } else { self.state = .available(info); Log.info("update available \(info.version)") }
                } else { self.state = .upToDate }
            }
        }.resume()
    }

    func download() {
        guard case .available(let info) = state, let url = URL(string: info.url) else { return }
        state = .downloading(info)
        var req = URLRequest(url: url, timeoutInterval: 60)
        req.setValue("NCIDock/\(current)", forHTTPHeaderField: "User-Agent")
        URLSession.shared.downloadTask(with: req) { [weak self] tmp, resp, err in
            // El archivo temporal desaparece al volver: se lee aquí mismo.
            var result: State
            if let tmp, err == nil, (resp as? HTTPURLResponse)?.statusCode == 200, (resp as? HTTPURLResponse)?.url?.scheme == "https" || self?.insecureOK == true,
               let size = (try? FileManager.default.attributesOfItem(atPath: tmp.path)[.size] as? Int), size < 200 * 1024 * 1024,
               let data = try? Data(contentsOf: tmp) {
                let sum = SHA256.hash(data: data).map { String(format: "%02x", $0) }.joined()
                if sum == info.sha256 {
                    let dest = (FileManager.default.urls(for: .downloadsDirectory, in: .userDomainMask).first ?? URL(fileURLWithPath: NSHomeDirectory()))
                        .appendingPathComponent("NCIDock-\(info.version)-macos.zip")
                    try? FileManager.default.removeItem(at: dest)
                    do { try data.write(to: dest, options: .atomic); result = .downloaded(info, dest) }
                    catch { result = .failed(tr("No se pudo guardar la descarga")) }
                } else { result = .failed(tr("La descarga no coincide con la huella publicada y se descartó")); Log.info("update hash mismatch") }
            } else { result = .failed(tr("No se pudo descargar la actualización")); Log.info("update download failed") }
            DispatchQueue.main.async {
                self?.state = result
                if case .downloaded(_, let file) = result { self?.explain(file) }
            }
        }.resume()
    }

    /// Muestra el archivo y los tres pasos. Fuera del bloque que atiende los hooks: una ventana modal los frenaría.
    func explain(_ file: URL) {
        if headless { return }
        RunLoop.main.perform {
            NSWorkspace.shared.activateFileViewerSelecting([file])
            NSApp.activate(ignoringOtherApps: true)
            let a = NSAlert()
            a.messageText = tr("Actualización descargada y verificada")
            a.informativeText = tr("1. Elige «Salir de NCI Dock» en el menú.\n2. Abre el .zip y arrastra NCIDock a Aplicaciones, reemplazando la anterior.\n3. Ábrela con clic derecho › Abrir. Si macOS pide permisos de nuevo, concédelos.")
            a.runModal()
        }
    }

    func reveal() { if case .downloaded(_, let f) = state { NSWorkspace.shared.activateFileViewerSelecting([f]) } }
}
