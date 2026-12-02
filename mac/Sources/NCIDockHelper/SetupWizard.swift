import Foundation
import AppKit
import DockCore

/// Asistente de primer uso: instalar la app del teléfono, emparejar, conectar los agentes y elegir ajustes básicos.
/// Cada paso se puede saltar y todo se cambia después desde el menú. Solo se usa desde la cola principal.
final class SetupWizard: NSObject {
    static let shared = SetupWizard()

    private enum Page: Int, CaseIterable { case welcome, phone, pair, agents, options, done }

    private var window: NSWindow?
    private let body = NSView()
    private let primary = NSButton(title: "", target: nil, action: nil)
    private let back = NSButton(title: "", target: nil, action: nil)
    private let progress = NSTextField(labelWithString: "")
    private var page = Page.welcome
    private var poll: Timer?
    private var optionBoxes: [String: NSButton] = [:]
    private var agentBoxes: [String: NSButton] = [:]
    private var pairStatus: NSTextField?
    private var results: [String] = []

    /// Para pruebas: sustituyen al Llavero, a la autenticación del propietario y a los ajustes reales.
    var offerProvider: () -> (payload: String, code: String, detail: String)? = { PairingWindow.offer() }
    var ownerCheck: (String, @escaping (Bool) -> Void) -> Void = { OwnerAuth.confirm($0, done: $1) }
    var isPaired: () -> Bool = { DeviceRegistry.shared.current != nil }
    var pairedName: () -> String = { DeviceRegistry.shared.current?.name ?? "" }
    var downloadURL: String? = {
        let m = Updater.shared.manifestURL
        guard m.hasSuffix("update.json"), UpdateCheck.allowedDownload(manifestURL: m, url: m, allowInsecure: UpdateCheck.isLoopback(m)) else { return nil }
        return String(m.dropLast("update.json".count)) + "NCI-Dock-android.apk"
    }()

    // MARK: ciclo de vida

    var needsShowing: Bool { !Prefs.setupDone }

    func present() {
        if window == nil { build() }
        page = .welcome
        results = []
        render()
        window?.center(); window?.makeKeyAndOrderFront(nil)
        NSApp.activate(ignoringOtherApps: true)
    }

    /// Marca el asistente como hecho si la persona ya había configurado todo a mano (no se le vuelve a mostrar).
    func finishSilentlyIfConfigured() {
        if isPaired() || HookInstaller.status().claude || HookInstaller.status().codex { Prefs.setupDone = true }
    }

    private func build() {
        let w = NSWindow(contentRect: NSRect(x: 0, y: 0, width: 520, height: 560), styleMask: [.titled, .closable], backing: .buffered, defer: false)
        w.title = tr("Configurar NCI Dock"); w.isReleasedWhenClosed = false
        body.translatesAutoresizingMaskIntoConstraints = false
        primary.target = self; primary.action = #selector(next); primary.bezelStyle = .rounded; primary.keyEquivalent = "\r"
        back.target = self; back.action = #selector(previous); back.bezelStyle = .rounded
        progress.font = .systemFont(ofSize: 11); progress.textColor = .secondaryLabelColor
        let bar = NSStackView(views: [back, progress, NSView(), primary]); bar.orientation = .horizontal; bar.spacing = 12
        bar.translatesAutoresizingMaskIntoConstraints = false
        let root = NSView(); root.addSubview(body); root.addSubview(bar)
        NSLayoutConstraint.activate([
            body.topAnchor.constraint(equalTo: root.topAnchor, constant: 24), body.leadingAnchor.constraint(equalTo: root.leadingAnchor, constant: 30),
            body.trailingAnchor.constraint(equalTo: root.trailingAnchor, constant: -30), body.bottomAnchor.constraint(equalTo: bar.topAnchor, constant: -12),
            bar.leadingAnchor.constraint(equalTo: root.leadingAnchor, constant: 30), bar.trailingAnchor.constraint(equalTo: root.trailingAnchor, constant: -30),
            bar.bottomAnchor.constraint(equalTo: root.bottomAnchor, constant: -20),
        ])
        w.contentView = root
        window = w
    }

    /// Pantalla de un paso en una imagen, para revisar el diseño sin abrir la ventana (`--wizard-snapshot`).
    func snapshot(page index: Int) -> NSImage? {
        if window == nil { build() }
        page = Page(rawValue: index) ?? .welcome
        render()
        if page == .pair && pendingSnapshotCode { showCode() }
        guard let v = window?.contentView else { return nil }
        v.layoutSubtreeIfNeeded()
        guard let rep = v.bitmapImageRepForCachingDisplay(in: v.bounds) else { return nil }
        v.cacheDisplay(in: v.bounds, to: rep)
        let img = NSImage(size: v.bounds.size); img.addRepresentation(rep)
        return img
    }

    // MARK: navegación

    @objc private func previous() { go(-1) }

    @objc private func next() {
        if page == .options { applyOptions() }
        if page == .done { finish(); return }
        go(1)
    }

    private func go(_ d: Int) {
        guard let n = Page(rawValue: page.rawValue + d) else { return }
        page = n; render()
    }

    private func finish() {
        Prefs.setupDone = true
        poll?.invalidate()
        window?.close()
        DockStore.shared.changed()
    }

    // MARK: piezas

    private func label(_ text: String, size: CGFloat = 13, weight: NSFont.Weight = .regular, color: NSColor = .labelColor) -> NSTextField {
        let t = NSTextField(wrappingLabelWithString: text)
        t.font = .systemFont(ofSize: size, weight: weight); t.textColor = color
        t.preferredMaxLayoutWidth = 460
        return t
    }

    private func check(_ text: String, on: Bool, enabled: Bool = true) -> NSButton {
        let b = NSButton(checkboxWithTitle: text, target: nil, action: nil)
        b.state = on ? .on : .off; b.isEnabled = enabled
        return b
    }

    private func stack(_ views: [NSView], spacing: CGFloat = 12) -> NSStackView {
        let s = NSStackView(views: views); s.orientation = .vertical; s.alignment = .leading; s.spacing = spacing
        s.translatesAutoresizingMaskIntoConstraints = false
        return s
    }

    private func render() {
        poll?.invalidate(); pairStatus = nil
        body.subviews.forEach { $0.removeFromSuperview() }
        back.title = tr("Atrás"); back.isHidden = page == .welcome
        let steps = Page.allCases.count - 2
        progress.stringValue = page == .welcome || page == .done ? "" : tr("Paso {0} de {1}", page.rawValue, steps)
        let content: NSStackView
        switch page {
        case .welcome: content = welcome()
        case .phone: content = phone()
        case .pair: content = pair()
        case .agents: content = agents()
        case .options: content = options()
        case .done: content = done()
        }
        body.addSubview(content)
        NSLayoutConstraint.activate([content.topAnchor.constraint(equalTo: body.topAnchor), content.leadingAnchor.constraint(equalTo: body.leadingAnchor),
                                     content.trailingAnchor.constraint(lessThanOrEqualTo: body.trailingAnchor)])
    }

    // MARK: pasos

    private func welcome() -> NSStackView {
        primary.title = tr("Empezar")
        let icon = NSImageView(image: NSImage(systemSymbolName: "dock.rectangle", accessibilityDescription: nil) ?? NSImage())
        icon.contentTintColor = .controlAccentColor
        icon.symbolConfiguration = .init(pointSize: 54, weight: .light)
        return stack([icon, label(tr("Bienvenido a NCI Dock"), size: 24, weight: .bold),
                      label(tr("Convierte un teléfono Android en un dock táctil para tu Mac: verás qué hacen Claude Code y Codex, aprobarás permisos, controlarás la música y más.")),
                      label(tr("Te guiamos en cuatro pasos cortos: instalar la app en el teléfono, emparejarlo, conectar tus agentes y elegir ajustes básicos. Todo se puede cambiar después desde el menú."), color: .secondaryLabelColor),
                      label(tr("Nada sale de tu red local: el Mac y el teléfono hablan entre sí, cifrados."), color: .secondaryLabelColor)], spacing: 14)
    }

    private func phone() -> NSStackView {
        primary.title = tr("Ya está instalada")
        var views: [NSView] = [label(tr("Instala la app en el teléfono"), size: 20, weight: .bold)]
        if let url = downloadURL {
            let qr = NSImageView(image: PairingWindow.qr(url, scale: 8) ?? NSImage())
            qr.translatesAutoresizingMaskIntoConstraints = false
            qr.widthAnchor.constraint(equalToConstant: 190).isActive = true; qr.heightAnchor.constraint(equalToConstant: 190).isActive = true
            views += [qr, label(tr("Escanea este código con la cámara del teléfono, descarga el archivo y ábrelo. Si Android lo pide, permite instalar desde esa fuente: es un permiso de un solo uso."))]
            let l = label(url, size: 11, color: .secondaryLabelColor); l.isSelectable = true; views.append(l)
        } else {
            views.append(label(tr("Descarga el archivo .apk de la última versión desde la página de descargas del proyecto y ábrelo en el teléfono. Si Android lo pide, permite instalar desde esa fuente.")))
        }
        if PhoneUpdater.apk != nil, USBBridge.adbPath != nil {
            let b = NSButton(title: tr("Copiarla por cable USB"), target: self, action: #selector(copyByCable)); b.bezelStyle = .rounded
            views.append(b)
        }
        views.append(label(tr("¿Ya la tienes? Pasa al siguiente paso."), color: .secondaryLabelColor))
        return stack(views, spacing: 12)
    }

    @objc private func copyByCable() {
        PhoneUpdater.copy { ok, text in
            let a = NSAlert(); a.messageText = ok ? tr("App copiada al teléfono") : tr("No se copió la app"); a.informativeText = text
            a.beginSheetModal(for: self.window ?? NSWindow()) { _ in }
        }
    }

    private func pair() -> NSStackView {
        primary.title = isPaired() ? tr("Siguiente") : tr("Omitir por ahora")
        let title = label(tr("Empareja el teléfono"), size: 20, weight: .bold)
        let how = label(tr("Abre NCI Dock en el teléfono, toca «Escanear código QR» y apunta al código. El teléfono y el Mac deben estar en la misma red Wi‑Fi (o conectados por cable)."))
        let status = label("", size: 14, weight: .semibold); pairStatus = status
        var views: [NSView] = [title, how]
        if isPaired() {
            status.stringValue = tr("✓ Emparejado con «{0}»", pairedName()); status.textColor = .systemGreen
            views.append(status)
        } else {
            let show = NSButton(title: tr("Mostrar el código"), target: self, action: #selector(showCode)); show.bezelStyle = .rounded
            views += [label(tr("Por seguridad, mostrar el código pide tu contraseña o Touch ID."), color: .secondaryLabelColor), show, status]
        }
        poll = Timer.scheduledTimer(withTimeInterval: 1, repeats: true) { [weak self] _ in
            guard let self, self.page == .pair, self.isPaired() else { return }
            self.pairStatus?.stringValue = tr("✓ Emparejado con «{0}»", self.pairedName()); self.pairStatus?.textColor = .systemGreen
            self.primary.title = tr("Siguiente")
        }
        return stack(views, spacing: 12)
    }

    /// Solo para las capturas: muestra el código sin esperar a la autenticación.
    func showCodeForSnapshot() { pendingSnapshotCode = true }
    private var pendingSnapshotCode = false

    @objc private func showCode() {
        ownerCheck(tr("emparejar un teléfono con este Mac.")) { [weak self] ok in
            guard let self, ok, let offer = self.offerProvider(), let host = self.body.subviews.first as? NSStackView else { return }
            let qr = NSImageView(image: PairingWindow.qr(offer.payload) ?? NSImage())
            qr.translatesAutoresizingMaskIntoConstraints = false
            qr.widthAnchor.constraint(equalToConstant: 210).isActive = true; qr.heightAnchor.constraint(equalToConstant: 210).isActive = true
            let code = self.label(tr("Código manual: {0}", offer.code), size: 15, weight: .semibold); code.isSelectable = true
            let small = self.label(tr("Válido 5 minutos y 3 intentos. Funciona solo en la red local."), size: 11, color: .secondaryLabelColor)
            if let i = host.views.firstIndex(where: { ($0 as? NSButton)?.title == tr("Mostrar el código") }) {
                host.views[i].removeFromSuperview()
                host.insertArrangedSubview(qr, at: i); host.insertArrangedSubview(code, at: i + 1); host.insertArrangedSubview(small, at: i + 2)
            }
        }
    }

    private func detected(claude: Bool) -> Bool {
        let fm = FileManager.default, home = NSHomeDirectory()
        return claude ? (fm.fileExists(atPath: home + "/.claude") || fm.fileExists(atPath: "/Applications/Claude.app"))
                      : (fm.fileExists(atPath: home + "/.codex") || fm.fileExists(atPath: "/Applications/ChatGPT.app") || fm.fileExists(atPath: "/Applications/Codex.app"))
    }

    private func agents() -> NSStackView {
        primary.title = tr("Siguiente")
        let st = HookInstaller.status()
        let claude = check(detected(claude: true) ? tr("Claude Code (detectado)") : tr("Claude Code (no detectado)"), on: detected(claude: true) && !st.claude)
        let codex = check(detected(claude: false) ? tr("Codex / ChatGPT (detectado)") : tr("Codex / ChatGPT (no detectado)"), on: detected(claude: false) && !st.codex)
        agentBoxes = ["claude": claude, "codex": codex]
        if st.claude { claude.title = tr("Claude Code (ya conectado)"); claude.isEnabled = false }
        if st.codex { codex.title = tr("Codex / ChatGPT (ya conectado)"); codex.isEnabled = false }
        let go = NSButton(title: tr("Conectar"), target: self, action: #selector(connectAgents)); go.bezelStyle = .rounded
        let out = label("", size: 12, color: .secondaryLabelColor); out.identifier = NSUserInterfaceItemIdentifier("agentResults")
        return stack([label(tr("Conecta Claude Code y Codex"), size: 20, weight: .bold),
                      label(tr("NCI Dock usa los «hooks» oficiales de cada herramienta para mostrar qué hacen y pasar tus decisiones al dock. Antes de modificar su configuración guarda una copia y no toca tus hooks."))
                      , claude, codex, go, out,
                      label(tr("Las sesiones que ya estén abiertas hay que reiniciarlas. En Codex, además, confía en los hooks de NCI Dock en Ajustes › Hooks: sin tu confianza Codex no los ejecuta."), color: .secondaryLabelColor),
                      label(tr("Aunque no conectes Codex, el dock mostrará la actividad reciente de ChatGPT y Codex."), color: .secondaryLabelColor)], spacing: 12)
    }

    @objc private func connectAgents() {
        var lines: [String] = []
        func run(_ name: String, _ box: NSButton?, _ f: () throws -> Void) {
            guard let box, box.isEnabled, box.state == .on else { return }
            do { try f(); lines.append("✓ " + tr("{0}: conectado", name)); box.title = tr("{0} (ya conectado)", name); box.isEnabled = false }
            catch { lines.append("⚠ " + tr("{0}: {1}", name, error.localizedDescription)) }
        }
        run("Claude Code", agentBoxes["claude"], HookInstaller.installClaude)
        run("Codex", agentBoxes["codex"], HookInstaller.installCodex)
        if lines.isEmpty { lines = [tr("No hay nada que conectar.")] }
        if let out = body.subviews.first?.subviews.compactMap({ $0 as? NSTextField }).first(where: { $0.identifier?.rawValue == "agentResults" }) {
            out.stringValue = lines.joined(separator: "\n")
        }
        results += lines
        DockStore.shared.changed()
    }

    private func options() -> NSStackView {
        primary.title = tr("Siguiente")
        let start = check(tr("Abrir NCI Dock al encender el Mac (recomendado)"), on: Prefs.autoStart)
        let access = check(tr("Controlar el Mac desde el teléfono: teclas multimedia, ratón y teclado (pide el permiso de Accesibilidad)"), on: Controls.accessibilityGranted)
        let calendar = check(tr("Mostrar mi próxima reunión (pide el permiso de Calendario)"), on: CalendarService.shared.enabled)
        let media = check(tr("Mostrar Música y Spotify (pide el permiso de Automatización)"), on: Prefs.mediaEnabled)
        let updates = check(tr("Buscar actualizaciones automáticamente"), on: Prefs.updateChecks)
        optionBoxes = ["start": start, "access": access, "calendar": calendar, "media": media, "updates": updates]
        var views: [NSView] = [label(tr("Ajustes básicos"), size: 20, weight: .bold),
                               label(tr("Los permisos solo se piden si marcas la opción. Puedes cambiarlo cuando quieras desde el menú de NCI Dock."), color: .secondaryLabelColor),
                               start, access, calendar, media]
        if Updater.shared.configured { views.append(updates) }
        return stack(views, spacing: 14)
    }

    private func applyOptions() {
        guard let d = NSApp.delegate as? AppDelegate else { return }
        let on = { (k: String) in self.optionBoxes[k]?.state == .on }
        if on("start") != Prefs.autoStart { Prefs.autoStart = on("start"); AutoStart.set(Prefs.autoStart) }
        if on("access") && !Controls.accessibilityGranted { Controls.requestAccessibility() }
        if on("calendar") != CalendarService.shared.enabled { d.toggleCalendar() }
        if on("media") != Prefs.mediaEnabled { d.toggleMedia() }
        if Updater.shared.configured, on("updates") != Prefs.updateChecks { Prefs.updateChecks = on("updates"); if Prefs.updateChecks { Updater.shared.check() } }
    }

    private func done() -> NSStackView {
        primary.title = tr("Terminar")
        let st = HookInstaller.status()
        func line(_ ok: Bool, _ yes: String, _ no: String) -> NSTextField { label((ok ? "✓ " : "○ ") + (ok ? yes : no), color: ok ? .labelColor : .secondaryLabelColor) }
        return stack([label(tr("Todo listo"), size: 24, weight: .bold),
                      line(isPaired(), tr("Teléfono emparejado: {0}", pairedName()), tr("Teléfono sin emparejar (menú › Emparejar dispositivo…)")),
                      line(st.claude, tr("Claude Code conectado"), tr("Claude Code sin conectar (menú › Integraciones)")),
                      line(st.codex, tr("Codex conectado"), tr("Codex sin conectar (menú › Integraciones)")),
                      line(AutoStart.enabled, tr("Se abre al encender el Mac"), tr("No se abre solo al encender el Mac")),
                      label(tr("En el teléfono, sigue los «Primeros pasos» para que los avisos lleguen aunque haya otra app delante. Puedes repetir este asistente desde el menú: «Asistente de configuración…»."), color: .secondaryLabelColor)], spacing: 12)
    }
}

/// Si la app se abre desde Descargas o desde el .zip, ofrece moverla a Aplicaciones: ahí la esperan el inicio
/// automático y los hooks. Copia la app, le quita la marca de cuarentena de la copia y la abre.
enum AppMover {
    static var needsMoving: Bool {
        let p = Bundle.main.bundlePath
        return p.hasSuffix(".app") && !p.hasPrefix("/Applications/") && !p.hasPrefix(NSHomeDirectory() + "/Applications/")
            && ProcessInfo.processInfo.environment["NCIDOCK_NO_MOVE"] == nil
    }

    /// Devuelve true si la app se movió y esta copia debe terminar.
    static func offer() -> Bool {
        guard needsMoving, !Prefs.moveDeclined else { return false }
        NSApp.activate(ignoringOtherApps: true)
        let a = NSAlert()
        a.messageText = tr("¿Mover NCI Dock a Aplicaciones?")
        a.informativeText = tr("NCI Dock funciona mejor desde la carpeta Aplicaciones: ahí se abre solo al encender el Mac y se actualizan sus conexiones con Claude y Codex.")
        a.addButton(withTitle: tr("Mover y abrir")); a.addButton(withTitle: tr("Ahora no"))
        guard a.runModal() == .alertFirstButtonReturn else { Prefs.moveDeclined = true; return false }
        let src = Bundle.main.bundleURL, dst = URL(fileURLWithPath: "/Applications/NCIDock.app")
        do {
            let fm = FileManager.default
            if fm.fileExists(atPath: dst.path) {
                let busy = NSRunningApplication.runningApplications(withBundleIdentifier: "com.nciautomation.dock.helper").contains { $0.bundleURL == dst }
                if busy { NSRunningApplication.runningApplications(withBundleIdentifier: "com.nciautomation.dock.helper").filter { $0.bundleURL == dst }.forEach { $0.terminate() }; Thread.sleep(forTimeInterval: 1.5) }
                try fm.removeItem(at: dst)
            }
            try fm.copyItem(at: src, to: dst)
            let x = Process(); x.executableURL = URL(fileURLWithPath: "/usr/bin/xattr"); x.arguments = ["-dr", "com.apple.quarantine", dst.path]
            try? x.run(); x.waitUntilExit()
            NSWorkspace.shared.openApplication(at: dst, configuration: NSWorkspace.OpenConfiguration())
            Log.info("moved to /Applications")
            return true
        } catch {
            let e = NSAlert(); e.messageText = tr("No se pudo mover la app"); e.informativeText = error.localizedDescription + "\n" + tr("Arrástrala tú a la carpeta Aplicaciones.")
            e.runModal(); return false
        }
    }
}
