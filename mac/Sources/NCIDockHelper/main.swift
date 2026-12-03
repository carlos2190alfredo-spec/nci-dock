import AppKit
import ServiceManagement
import CoreImage
import UniformTypeIdentifiers
import DockCore

final class AppDelegate: NSObject, NSApplicationDelegate, NSMenuDelegate {
    var statusItem: NSStatusItem!
    var pairingWindow: PairingWindow?
    let store = DockStore.shared
    let server = DockServer.shared

    func applicationDidFinishLaunching(_ n: Notification) {
        // Abierta desde Descargas o desde el .zip: se ofrece moverla a Aplicaciones antes de nada.
        if AppMover.offer() { exit(0) }
        if let res = Bundle.main.resourceURL { I18n.shared.load(directory: res.appendingPathComponent("lang")) }
        I18n.shared.selectMac(chosen: Prefs.language)
        I18n.shared.selectDock(Prefs.phoneLanguage)
        // Una sola copia: si ya hay otra abierta (inicio automático y apertura manual), esta termina sin error.
        let mine = ProcessInfo.processInfo.processIdentifier
        if NSRunningApplication.runningApplications(withBundleIdentifier: "com.nciautomation.dock.helper").contains(where: { $0.processIdentifier != mine && !$0.isTerminated && $0.processIdentifier < mine }) {
            Log.info("another instance running: exiting"); exit(0)
        }
        NSAppleEventManager.shared().setEventHandler(self, andSelector: #selector(handleURL(_:reply:)),
                                                     forEventClass: AEEventClass(kInternetEventClass), andEventID: AEEventID(kAEGetURL))
        statusItem = NSStatusBar.system.statusItem(withLength: NSStatusItem.variableLength)
        updateIcon()
        let menu = NSMenu(); menu.delegate = self
        statusItem.menu = menu

        // Los hooks y temporizadores arrancan primero: nunca esperan al Llavero (que puede pedir
        // confirmación tras actualizar una compilación firmada ad hoc).
        AgentHub.shared.start()
        TimerService.shared.start()
        MediaService.shared.start()
        CalendarService.shared.start()
        store.onChange = { [weak self] in self?.server.broadcastSnapshot(); self?.updateIcon(); ApprovalPanel.shared.update() }
        RemoteControl.shared.onChange = { [weak self] in self?.updateIcon() }
        MacNotices.shared.start()
        CodexActivity.shared.start()
        Updater.shared.start()
        USBBridge.shared.start()
        if Prefs.autoStart {
            AutoStart.set(true)
            if AutoStart.handOffToAgent() { exit(0) }
        }
        Log.info("launched by agent=\(AutoStart.launchedByAgent)")
        KeepAwake.shared.apply()
        LowPower.startObserving()
        UsageService.shared.hasDock = { [weak self] in !(self?.server.connectedDevices.isEmpty ?? true) }
        UsageService.shared.start()
        // Estado de reproducción en tiempo real, solo mientras hay un dock conectado.
        let audio = Timer.scheduledTimer(withTimeInterval: 1.5, repeats: true) { [weak self] _ in
            guard let self, !self.server.connectedDevices.isEmpty else { return }
            if AudioNow.refresh() { self.store.changed() }
            if ContextControls.shared.refresh() { self.store.changed() }
            BrowserSkip.shared.tick()
        }
        audio.tolerance = 0.3
        server.onPeersChanged = { [weak self] in
            guard let self else { return }
            MetricsService.shared.reschedule(peers: self.server.connectedDevices.count)
            self.updateIcon()
        }
        DispatchQueue.global(qos: .userInitiated).async {
            _ = DeviceRegistry.shared // lectura del Llavero fuera del hilo principal
            DispatchQueue.main.async {
                self.server.start()
                // Primer uso: se abre el asistente. Quien ya lo configuró a mano no lo ve.
                SetupWizard.shared.finishSilentlyIfConfigured()
                if SetupWizard.shared.needsShowing { DispatchQueue.main.asyncAfter(deadline: .now() + 1.5) { SetupWizard.shared.present() } }
                // Publicar el servicio Bluetooth puede tardar: nunca debe retrasar la conexión por red.
                DispatchQueue.main.asyncAfter(deadline: .now() + 6) { if Prefs.bluetoothEnabled { BluetoothServer.shared.start() } }
            }
        }
        MetricsService.shared.reschedule(peers: 0)
        // Anota cuándo cambia el permiso de Accesibilidad (sin pedirlo).
        var trusted = Controls.accessibilityGranted
        Log.info("accessibility granted=\(trusted)")
        Timer.scheduledTimer(withTimeInterval: 5, repeats: true) { [weak self] _ in
            let t = Controls.accessibilityGranted
            if t != trusted { trusted = t; Log.info("accessibility changed granted=\(t)"); self?.store.changed() }
            RemoteControl.shared.resumeIfPermanent()
        }
        let trust = Timer.scheduledTimer(withTimeInterval: 15, repeats: true) { [weak self] _ in
            guard let self, !self.server.connectedDevices.isEmpty else { return }
            self.server.enforceTrust()
        }
        trust.tolerance = 3
        Timer.scheduledTimer(withTimeInterval: 60, repeats: true) { [weak self] _ in
            self?.store.sweep(); DeviceRegistry.shared.persistLastSeen(); StatsService.shared.persist()
        }

        let ws = NSWorkspace.shared.notificationCenter
        ws.addObserver(forName: NSWorkspace.willSleepNotification, object: nil, queue: .main) { [weak self] _ in
            self?.store.macState = "goingToSleep"
            var m = ServerMessage(type: "sleeping"); m.message = trd("El Mac entra en reposo")
            self?.server.broadcast(m)
            Log.info("mac will sleep")
        }
        ws.addObserver(forName: NSWorkspace.didWakeNotification, object: nil, queue: .main) { [weak self] _ in
            self?.store.macState = "awake"
            MetricsService.shared.sampleNow()
            self?.server.restart() // reanuncia Bonjour tras cambios de red/IP
            USBBridge.shared.start()
            if Prefs.bluetoothEnabled { BluetoothServer.shared.stop(); DispatchQueue.main.asyncAfter(deadline: .now() + 3) { BluetoothServer.shared.start() } }
            self?.store.changed()
            Log.info("mac did wake")
        }
        NotificationCenter.default.addObserver(forName: .ncidockPaired, object: nil, queue: .main) { [weak self] _ in
            self?.pairingWindow?.showPaired()
        }
        Log.info("helper started version=\(Bundle.main.infoDictionary?["CFBundleShortVersionString"] ?? "?")")
    }

    func updateIcon() {
        let pending = store.snapshot().requests.filter { $0.status == .pending }.count
        let connected = !server.connectedDevices.isEmpty
        let name = pending > 0 ? "exclamationmark.bubble.fill" : (RemoteControl.shared.isOn ? "cursorarrow.rays" : (connected ? "dock.rectangle" : "rectangle.dashed"))
        let img = NSImage(systemSymbolName: name, accessibilityDescription: "NCI Dock")
        img?.isTemplate = true
        statusItem.button?.image = img
        statusItem.button?.title = pending > 0 ? " \(pending)" : ""
        statusItem.button?.imagePosition = .imageLeading
    }

    // MARK: menú

    func menuNeedsUpdate(_ menu: NSMenu) {
        menu.removeAllItems()
        let reg = DeviceRegistry.shared
        let connected = server.connectedDevices
        let header = NSMenuItem(title: "NCI Dock", action: nil, keyEquivalent: ""); header.isEnabled = false
        menu.addItem(header)
        let names = connected.compactMap { reg.devices[$0]?.name }
        let via = server.activeTransports.map { ["usb": tr("cable"), "wifi": "Wi‑Fi", "bluetooth": "Bluetooth"][$0] ?? $0 }
        menu.addItem(info(connected.isEmpty ? tr("Sin dock conectado") : tr("Conectado: {0} · {1}", names.joined(separator: ", "), via.joined(separator: " + "))))
        if let t = server.lastSyncAt {
            let f = DateFormatter(); f.locale = Self.dateLocale; f.dateFormat = "h:mm:ss a"
            menu.addItem(info(tr("Última sincronización: {0}", f.string(from: Date(timeIntervalSince1970: t)))))
        }
        if let e = server.listenError { menu.addItem(info(tr("Red: {0}", e))) }
        let pending = store.snapshot().requests.filter { $0.status == .pending }
        if !pending.isEmpty { menu.addItem(info(tr("Solicitudes pendientes: {0}", pending.count))) }
        menu.addItem(.separator())

        let remote = RemoteControl.shared.isOn
        menu.addItem(check(remote ? tr("Control remoto ACTIVO (pulsa para detener)") : tr("Activar control remoto") + (Prefs.remotePermanent ? "" : tr(" (se apaga tras 10 min sin uso)")), remote, #selector(toggleRemote)))
        menu.addItem(check(tr("Control remoto permanente (no se apaga; en pausa si el Mac está bloqueado)"), Prefs.remotePermanent, #selector(toggleRemotePermanent)))
        menu.addItem(.separator())
        menu.addItem(check(tr("Mantener el Mac despierto"), KeepAwake.shared.active, #selector(toggleKeepAwake)))
        if let d = reg.current {
            let f = DateFormatter(); f.locale = Self.dateLocale; f.dateFormat = "EEE d MMM, h:mm a"
            let until = d.trustedUntil.map { f.string(from: Date(timeIntervalSince1970: $0)) } ?? "—"
            menu.addItem(info(d.isTrusted ? tr("Permiso del teléfono válido hasta {0}", until) : tr("⚠ Permiso del teléfono VENCIDO")))
            menu.addItem(item(tr("Autorizar 5 días más…"), #selector(renewTrust)))
            if d.isTrusted { menu.addItem(item(tr("Bloquear el teléfono ahora"), #selector(lockPhone))) }
        }
        menu.addItem(item(tr("Emparejar dispositivo…"), #selector(pair)))
        menu.addItem(item(tr("Asistente de configuración…"), #selector(openSetup)))
        if Updater.shared.configured && Prefs.updateChecks {
            switch Updater.shared.state {
            case .available(let i): menu.addItem(item(tr("⬆ Hay una versión nueva: {0}. Descargar…", i.version), #selector(downloadUpdate)))
            case .downloading(let i): menu.addItem(info(tr("Descargando {0}…", i.version)))
            case .downloaded(let i, _): menu.addItem(item(tr("Versión {0} descargada: mostrar en Finder", i.version), #selector(revealUpdate)))
            case .failed(let why): menu.addItem(info("⚠ " + why))
            default: break
            }
        }
        if let available = PhoneUpdater.availableVersion {
            let installed = PhoneUpdater.phoneVersion.map { String($0.split(separator: "-").first ?? "") }
            menu.addItem(info(tr("App del teléfono: {0} · en este Mac: {1}", installed ?? tr("versión sin informar"), available)))
            if let v = PhoneUpdater.phoneVersion, !v.hasSuffix("-sideload") {
                // Instalar la variante reducida encima quitaría la lectura de avisos del teléfono.
                menu.addItem(info(tr("El teléfono usa la variante completa: actualízala con adb")))
            } else if installed != available { menu.addItem(item(tr("Copiar la app al teléfono por cable…"), #selector(updatePhone))) }
        }
        let con = NSMenuItem(title: tr("Conexión"), action: nil, keyEquivalent: ""); let cm = NSMenu()
        cm.addItem(info(tr("Wi‑Fi: puerto {0}", Prefs.port)))
        cm.addItem(check(tr("Cable USB — {0}", tr(USBBridge.shared.status)), Prefs.usbEnabled, #selector(toggleUSB)))
        cm.addItem(check(tr("Bluetooth — {0}", tr(BluetoothServer.shared.status)), Prefs.bluetoothEnabled, #selector(toggleBluetooth)))
        con.submenu = cm; menu.addItem(con)
        let devs = NSMenuItem(title: tr("Dispositivos emparejados"), action: nil, keyEquivalent: "")
        let dm = NSMenu()
        if reg.devices.isEmpty { dm.addItem(info(tr("Ninguno"))) }
        for d in reg.devices.values.sorted(by: { $0.pairedAt < $1.pairedAt }) {
            let on = connected.contains(d.id) ? " · " + tr("conectado") : ""
            let mi = NSMenuItem(title: tr("Revocar «{0}»{1}", d.name, on), action: #selector(revoke(_:)), keyEquivalent: "")
            mi.representedObject = d.id; mi.target = self
            dm.addItem(mi)
        }
        devs.submenu = dm
        menu.addItem(devs)
        menu.addItem(.separator())

        let integ = NSMenuItem(title: tr("Integraciones"), action: nil, keyEquivalent: ""); let im = NSMenu()
        let hs = HookInstaller.status()
        im.addItem(item(hs.claude ? tr("Claude Code: quitar hooks") : tr("Claude Code: instalar hooks"), #selector(toggleClaudeHooks)))
        im.addItem(item(hs.codex ? tr("Codex: quitar hooks") : tr("Codex: instalar hooks"), #selector(toggleCodexHooks)))
        im.addItem(.separator())
        im.addItem(check(tr("Responder a Claude desde el dock"), Prefs.claudeDockDecisions, #selector(toggleClaudeDecisions)))
        im.addItem(check(tr("Cambiar modo desde el dock (incluye omitir permisos)"), Prefs.allowBypass, #selector(toggleAllowBypass)))
        im.addItem(item(tr("Preparar permiso para reiniciar y apagar…"), #selector(preparePower)))
        im.addItem(check(tr("Retener avisos de Codex para el dock si el Mac está inactivo"), Prefs.codexHoldWhenIdle, #selector(toggleCodexHold)))
        im.addItem(check(tr("Retener SIEMPRE los avisos de Codex (decides en la ventana o el dock)"), Prefs.codexHoldAlways, #selector(toggleCodexHoldAlways)))
        im.addItem(check(tr("ChatGPT y Codex: mostrar actividad reciente (experimental)"), Prefs.codexActivity, #selector(toggleCodexActivity)))
        if Prefs.codexActivity { im.addItem(check(tr("Mostrar en el dock los títulos de las conversaciones de ChatGPT"), Prefs.codexTitles, #selector(toggleCodexTitles))) }
        im.addItem(check(tr("Ventana flotante en el Mac para decidir y responder"), Prefs.macWindow, #selector(toggleMacWindow)))
        im.addItem(check(tr("Avisos del Mac en el dock (experimental, usa Accesibilidad)"), Prefs.macNotices, #selector(toggleMacNotices)))
        if Prefs.macNotices { im.addItem(info(tr("Avisos captados desde el arranque: {0}", MacNotices.shared.capturedCount))) }
        im.addItem(.separator())
        im.addItem(check(tr("Música y Spotify (pide permiso de Automatización)"), Prefs.mediaEnabled, #selector(toggleMedia)))
        for i in Integrations.current(forDock: false) {
            let mark = ["connected": "●", "needsSetup": "◐", "denied": "✕", "unavailable": "○"][i.status] ?? "?"
            im.addItem(info("\(mark) \(i.name) — \(i.note)"))
        }
        integ.submenu = im
        menu.addItem(integ)

        let bm = NSMenuItem(title: tr("Mandos del dock"), action: nil, keyEquivalent: ""); let bmm = NSMenu()
        bmm.addItem(info(tr("Solo lo que actives aquí aparece en el teléfono")))
        bmm.addItem(check(Controls.accessibilityGranted ? tr("Teclas multimedia (permitidas)") : tr("Permitir teclas multimedia y bloqueo…"),
                          Controls.accessibilityGranted, #selector(allowMediaKeys)))
        bmm.addItem(.separator())
        for b in ActionBoard.builtins {
            let m = check(tr(b.title), ActionBoard.shared.items.contains { $0.id == b.id }, #selector(toggleBuiltin(_:)))
            m.representedObject = b.id; bmm.addItem(m)
        }
        bmm.addItem(.separator())
        for a in ActionBoard.shared.items where a.kind == "app" || a.kind == "shortcut" {
            let m = item(tr("Quitar «{0}» ({1})", a.title, a.kind == "app" ? "app" : tr("atajo")), #selector(removeAction(_:)))
            m.representedObject = a.id; bmm.addItem(m)
        }
        bmm.addItem(item(tr("Añadir app…"), #selector(addAppAction)))
        bmm.addItem(item(tr("Añadir atajo de Atajos…"), #selector(addShortcutAction)))
        bm.submenu = bmm
        menu.addItem(bm)
        menu.addItem(check(tr("Mostrar próxima reunión (pide permiso de Calendario)"), CalendarService.shared.enabled, #selector(toggleCalendar)))

        let tm = NSMenuItem(title: tr("Temporizador"), action: nil, keyEquivalent: ""); let tmm = NSMenu()
        tmm.addItem(item(tr("Iniciar enfoque de 25 min"), #selector(focus25)))
        tmm.addItem(item(tr("Pausar / reanudar"), #selector(timerPauseResume)))
        tmm.addItem(item(tr("Cancelar"), #selector(timerCancel)))
        tmm.addItem(.separator())
        tmm.addItem(info(tr("Siri: Atajos › «Abrir URL» ncidock://timer/start?minutes=25")))
        tm.submenu = tmm
        menu.addItem(tm)
        menu.addItem(.separator())

        menu.addItem(check(tr("Iniciar siempre (al encender, reiniciar y reabrir si se cierra) — {0}", AutoStart.statusText), AutoStart.enabled, #selector(toggleAutoStart)))
        if Updater.shared.configured {
            menu.addItem(check(tr("Buscar actualizaciones automáticamente"), Prefs.updateChecks, #selector(toggleUpdateChecks)))
            menu.addItem(item(tr("Buscar actualizaciones ahora"), #selector(checkUpdatesNow)))
        }
        menu.addItem(languageMenu())
        menu.addItem(item(tr("Mostrar registro"), #selector(showLog)))
        menu.addItem(item(tr("Salir de NCI Dock"), #selector(quit)))
    }

    private func info(_ t: String) -> NSMenuItem { let m = NSMenuItem(title: t, action: nil, keyEquivalent: ""); m.isEnabled = false; return m }
    private func item(_ t: String, _ s: Selector) -> NSMenuItem { let m = NSMenuItem(title: t, action: s, keyEquivalent: ""); m.target = self; return m }
    private func check(_ t: String, _ on: Bool, _ s: Selector) -> NSMenuItem { let m = item(t, s); m.state = on ? .on : .off; return m }

    private static var dateLocale: Locale { Locale(identifier: I18n.shared.macCode == "es" ? "es_US" : "en_US") }

    /// El título va en dos idiomas para encontrarlo aunque el menú esté en uno que no se entiende.
    private func languageMenu() -> NSMenuItem {
        let m = NSMenuItem(title: "Idioma · Language", action: nil, keyEquivalent: ""); let sub = NSMenu()
        for c in [(code: "", name: tr("Automático (idioma del Mac)"))] + I18n.shared.choices {
            let i = check(c.name, Prefs.language == c.code, #selector(selectLanguage(_:)))
            i.representedObject = c.code; sub.addItem(i)
        }
        m.submenu = sub
        return m
    }

    @objc func selectLanguage(_ s: NSMenuItem) {
        guard let code = s.representedObject as? String else { return }
        Prefs.language = code
        I18n.shared.selectMac(chosen: code)
        DockStore.shared.changed() // reconstruye el menú y actualiza el dock
    }

    @objc func updatePhone() {
        PhoneUpdater.copy { ok, text in
            // Fuera del bloque de la cola principal: una ventana modal ahí frenaría los hooks.
            RunLoop.main.perform {
                NSApp.activate(ignoringOtherApps: true)
                let a = NSAlert()
                a.messageText = ok ? tr("App copiada al teléfono") : tr("No se copió la app")
                a.informativeText = text
                a.runModal()
            }
        }
    }

    @objc func lockPhone() {
        guard let id = DeviceRegistry.shared.current?.id else { return }
        DeviceRegistry.shared.lockNow(id)
        server.enforceTrust()
    }

    @objc func renewTrust() {
        if let id = DeviceRegistry.shared.current?.id { TrustRenewal.shared.renew(id) }
    }

    /// Mostrar el código exige ser el propietario del Mac (también si se pide con ncidock://pair).
    @objc func pair() {
        let replaced = DeviceRegistry.shared.current.map { tr(" Sustituirá a «{0}».", $0.name) } ?? ""
        OwnerAuth.confirm(tr("emparejar un teléfono con este Mac.") + replaced) { ok in
            guard ok else { return }
            if self.pairingWindow == nil { self.pairingWindow = PairingWindow() }
            self.pairingWindow?.present()
            NSApp.activate(ignoringOtherApps: true)
        }
    }

    @objc func revoke(_ sender: NSMenuItem) {
        guard let id = sender.representedObject as? String, let d = DeviceRegistry.shared.devices[id] else { return }
        let a = NSAlert()
        a.messageText = tr("¿Revocar «{0}»?", d.name)
        a.informativeText = tr("El dispositivo dejará de recibir datos de este Mac y tendrá que emparejarse de nuevo.")
        a.addButton(withTitle: tr("Revocar")); a.addButton(withTitle: tr("Cancelar"))
        a.buttons.first?.hasDestructiveAction = true
        NSApp.activate(ignoringOtherApps: true)
        if a.runModal() == .alertFirstButtonReturn {
            DeviceRegistry.shared.revoke(id)
            server.disconnect(device: id)
        }
    }

    private func runInstall(_ f: () throws -> Void, done: String) {
        do { try f(); notify(done) } catch {
            let a = NSAlert(); a.messageText = tr("No se modificó la configuración"); a.informativeText = error.localizedDescription; a.runModal()
        }
        store.changed()
    }

    @objc func toggleClaudeHooks() {
        if HookInstaller.status().claude {
            runInstall(HookInstaller.uninstallClaude, done: tr("Hooks de Claude Code retirados (copia en Application Support/NCIDock/backups)."))
        } else {
            runInstall(HookInstaller.installClaude, done: tr("Hooks de Claude Code instalados. Se aplican a las sesiones nuevas."))
        }
    }

    @objc func toggleCodexHooks() {
        if HookInstaller.status().codex {
            runInstall(HookInstaller.uninstallCodex, done: tr("Hooks de Codex retirados."))
        } else {
            runInstall(HookInstaller.installCodex, done: tr("Hooks de Codex instalados. Confírmalos en Codex › Ajustes › Hooks (o /hooks en la terminal)."))
        }
    }

    @objc func toggleClaudeDecisions() { Prefs.claudeDockDecisions.toggle() }
    @objc func toggleCodexHold() { Prefs.codexHoldWhenIdle.toggle() }
    @objc func toggleMedia() {
        Prefs.mediaEnabled.toggle()
        MediaService.shared.refresh() // el primer acceso dispara la solicitud de Automatización de macOS
        store.changed()
    }

    @objc func toggleKeepAwake() { KeepAwake.shared.set(!KeepAwake.shared.active) }
    @objc func toggleAllowBypass() {
        if !Prefs.allowBypass {
            let a = NSAlert()
            a.alertStyle = .critical
            a.messageText = tr("¿Permitir «omitir permisos» desde el teléfono?")
            a.informativeText = tr("En ese modo el agente ejecuta cualquier acción sin preguntar: borrar archivos, publicar o enviar. Quien tenga el teléfono emparejado podrá activarlo (con doble confirmación en el dock).")
            a.addButton(withTitle: tr("Cancelar")); a.addButton(withTitle: tr("Permitir"))
            NSApp.activate(ignoringOtherApps: true)
            if a.runModal() != .alertSecondButtonReturn { return }
        }
        Prefs.allowBypass.toggle()
        Log.info("allow bypass from dock=\(Prefs.allowBypass)")
        store.changed()
    }
    @objc func preparePower() {
        notify(Power.preflightPermission() ? tr("Permiso listo: el dock podrá reiniciar y apagar este Mac.") : tr("Activa «System Events» para NCI Dock en Ajustes del Sistema › Privacidad y seguridad › Automatización."))
    }

    @objc func toggleRemote() {
        if RemoteControl.shared.isOn { RemoteControl.shared.stopByUser(tr("detenido en el menú")) }
        else if !Controls.accessibilityGranted { explainAccessibility() }
        else { RemoteControl.shared.enable() }
        updateIcon()
    }
    @objc func toggleRemotePermanent() {
        if Prefs.remotePermanent { RemoteControl.shared.stopByUser(tr("modo permanente desactivado")) }
        else {
            Prefs.remotePermanent = true
            if !Controls.accessibilityGranted { explainAccessibility() }
            RemoteControl.shared.disable(tr("cambio de modo"))
            RemoteControl.shared.resumeIfPermanent()
        }
        updateIcon(); store.changed()
    }

    /// Explica qué falta, muestra el aviso del sistema y abre el panel exacto de Ajustes.
    private func explainAccessibility() {
        Log.info("accessibility not granted: explaining")
        Controls.requestAccessibility()
        let a = NSAlert()
        a.messageText = tr("Falta el permiso de Accesibilidad")
        a.informativeText = tr("En Ajustes del Sistema › Privacidad y seguridad › Accesibilidad, enciende el interruptor de «NCIDock». Si no está en la lista, pulsa «+» y elige /Applications/NCIDock.app. Después vuelve a activar el control remoto.")
        a.addButton(withTitle: tr("Abrir Accesibilidad")); a.addButton(withTitle: tr("Cerrar"))
        NSApp.activate(ignoringOtherApps: true)
        if a.runModal() == .alertFirstButtonReturn,
           let url = URL(string: "x-apple.systempreferences:com.apple.preference.security?Privacy_Accessibility") {
            NSWorkspace.shared.open(url)
        }
    }

    @objc func toggleUSB() {
        Prefs.usbEnabled.toggle()
        if Prefs.usbEnabled { USBBridge.shared.start() } else { USBBridge.shared.removeTunnels() }
    }
    @objc func toggleBluetooth() {
        Prefs.bluetoothEnabled.toggle()
        if Prefs.bluetoothEnabled { BluetoothServer.shared.start() } else { BluetoothServer.shared.stop() }
    }
    @objc func toggleCodexHoldAlways() { Prefs.codexHoldAlways.toggle() }
    @objc func toggleCodexActivity() { Prefs.codexActivity.toggle(); CodexActivity.shared.refresh(); store.changed() }
    @objc func toggleCodexTitles() { Prefs.codexTitles.toggle(); CodexActivity.shared.refresh() }
    @objc func openSetup() { SetupWizard.shared.present() }
    @objc func downloadUpdate() { Updater.shared.download() }
    @objc func revealUpdate() { Updater.shared.reveal() }
    @objc func checkUpdatesNow() { Updater.shared.check() }
    @objc func toggleUpdateChecks() { Prefs.updateChecks.toggle(); if Prefs.updateChecks { Updater.shared.check() }; store.changed() }
    @objc func toggleMacWindow() { Prefs.macWindow.toggle(); ApprovalPanel.shared.update() }
    @objc func toggleMacNotices() {
        Prefs.macNotices.toggle()
        if Prefs.macNotices && !Controls.accessibilityGranted { Controls.requestAccessibility() }
        MacNotices.shared.start(); store.changed()
    }

    @objc func allowMediaKeys() {
        if Controls.accessibilityGranted { notify(tr("El permiso se retira en Ajustes del Sistema › Privacidad y seguridad › Accesibilidad.")) }
        else { Controls.requestAccessibility() }
    }
    @objc func toggleBuiltin(_ s: NSMenuItem) { if let id = s.representedObject as? String { ActionBoard.shared.toggleBuiltin(id) } }
    @objc func removeAction(_ s: NSMenuItem) { if let id = s.representedObject as? String { ActionBoard.shared.remove(id) } }
    @objc func toggleCalendar() { CalendarService.shared.toggle() }

    @objc func addAppAction() {
        let p = NSOpenPanel()
        p.title = tr("Elige una app para el dock")
        p.directoryURL = URL(fileURLWithPath: "/Applications")
        p.allowedContentTypes = [.application]
        p.allowsMultipleSelection = true
        NSApp.activate(ignoringOtherApps: true)
        guard p.runModal() == .OK else { return }
        for u in p.urls {
            ActionBoard.shared.add(kind: "app", title: u.deletingPathExtension().lastPathComponent, value: u.path)
        }
    }

    @objc func addShortcutAction() {
        let names = ActionBoard.availableShortcuts()
        guard !names.isEmpty else { return notify(tr("No hay atajos en la app Atajos de este Mac.")) }
        let a = NSAlert()
        a.messageText = tr("Añadir atajo al dock")
        a.informativeText = tr("Podrás ejecutarlo desde el teléfono. Revisa antes qué hace.")
        let pop = NSPopUpButton(frame: NSRect(x: 0, y: 0, width: 320, height: 26))
        pop.addItems(withTitles: names)
        a.accessoryView = pop
        a.addButton(withTitle: tr("Añadir")); a.addButton(withTitle: tr("Cancelar"))
        NSApp.activate(ignoringOtherApps: true)
        if a.runModal() == .alertFirstButtonReturn, let n = pop.titleOfSelectedItem {
            ActionBoard.shared.add(kind: "shortcut", title: n, value: n)
        }
    }

    @objc func focus25() { TimerService.shared.command(action: "start", id: nil, minutes: 25, label: trMark("Enfoque"), alertOn: "dock", origin: "mac") }
    @objc func timerPauseResume() {
        let t = TimerService.shared.timers.last { $0.state == .running || $0.state == .paused }
        guard let t else { return }
        TimerService.shared.command(action: t.state == .running ? "pause" : "resume", id: t.id, minutes: nil, label: nil, alertOn: nil, origin: "mac")
    }
    @objc func timerCancel() { TimerService.shared.command(action: "cancel", id: nil, minutes: nil, label: nil, alertOn: nil, origin: "mac") }

    @objc func toggleAutoStart() {
        Prefs.autoStart = !AutoStart.enabled
        AutoStart.set(Prefs.autoStart)
        if Prefs.autoStart && !AutoStart.enabled { notify(tr("No se pudo activar el inicio automático.")) }
    }

    @objc func showLog() { NSWorkspace.shared.open(Log.url) }
    @objc func quit() { NSApp.terminate(nil) }

    private func notify(_ text: String) {
        let a = NSAlert(); a.messageText = "NCI Dock"; a.informativeText = text
        NSApp.activate(ignoringOtherApps: true); a.runModal()
    }

    /// ncidock://timer/start?minutes=25&label=Enfoque&alert=dock&source=siri
    /// Esquema de lista cerrada: solo acciones de temporizador.
    @objc func handleURL(_ event: NSAppleEventDescriptor, reply: NSAppleEventDescriptor) {
        guard let s = event.paramDescriptor(forKeyword: keyDirectObject)?.stringValue, let u = URLComponents(string: s),
              u.scheme == "ncidock" else { return }
        if u.host == "pair" { pair(); return } // solo muestra la ventana en este Mac
        guard u.host == "timer" else { return }
        let q = Dictionary((u.queryItems ?? []).map { ($0.name, $0.value ?? "") }, uniquingKeysWith: { a, _ in a })
        let action = u.path.trimmingCharacters(in: CharacterSet(charactersIn: "/"))
        guard ["start", "pause", "resume", "cancel"].contains(action) else { return }
        TimerService.shared.command(action: action, id: nil, minutes: q["minutes"].flatMap(Double.init),
                                    label: q["label"], alertOn: q["alert"], origin: q["source"] == "siri" ? "siri" : "mac")
    }
}

/// Ventana de emparejamiento: QR + código manual de un solo uso (5 minutos, 3 intentos).
final class PairingWindow: NSObject {
    let window: NSWindow
    let image = NSImageView()
    let code = NSTextField(labelWithString: "")
    let detail = NSTextField(wrappingLabelWithString: "")
    let status = NSTextField(labelWithString: "")
    var expiry: Timer?

    override init() {
        window = NSWindow(contentRect: NSRect(x: 0, y: 0, width: 420, height: 600), styleMask: [.titled, .closable],
                          backing: .buffered, defer: false)
        window.title = tr("Emparejar NCI Dock")
        window.isReleasedWhenClosed = false
        super.init()
        let title = NSTextField(labelWithString: tr("Escanea con NCI Dock en el teléfono"))
        title.font = .systemFont(ofSize: 17, weight: .semibold)
        code.font = .monospacedSystemFont(ofSize: 22, weight: .bold)
        code.isSelectable = true
        detail.font = .systemFont(ofSize: 12)
        detail.textColor = .secondaryLabelColor
        status.font = .systemFont(ofSize: 13, weight: .medium)
        image.imageScaling = .scaleProportionallyUpOrDown
        let newCode = NSButton(title: tr("Generar código nuevo"), target: self, action: #selector(askForNewCode))
        let stack = NSStackView(views: [title, image, NSTextField(labelWithString: tr("Código manual:")), code, detail, status, newCode])
        stack.orientation = .vertical; stack.alignment = .centerX; stack.spacing = 10
        stack.edgeInsets = NSEdgeInsets(top: 20, left: 20, bottom: 20, right: 20)
        image.translatesAutoresizingMaskIntoConstraints = false
        image.widthAnchor.constraint(equalToConstant: 280).isActive = true
        image.heightAnchor.constraint(equalToConstant: 280).isActive = true
        detail.preferredMaxLayoutWidth = 370
        window.contentView = stack
    }

    func present() { refresh(); window.center(); window.makeKeyAndOrderFront(nil) }

    /// «Generar código nuevo» vuelve a pedir autorización.
    @objc func askForNewCode() {
        OwnerAuth.confirm(tr("generar un código de emparejamiento nuevo")) { ok in if ok { self.refresh() } }
    }

    /// Crea un código de un solo uso. Quien lo llama ya comprobó al propietario.
    static func offer() -> (payload: String, code: String, detail: String)? {
        let reg = DeviceRegistry.shared
        let offer = reg.newOffer()
        let token = Base32.encode(offer.token)
        let ips = NetInfo.localIPv4()
        let host = ips.first ?? "?"
        let name = (Host.current().localizedName ?? "Mac").addingPercentEncoding(withAllowedCharacters: .urlQueryAllowed) ?? "Mac"
        let payload = "ncidock://pair?v=1&h=\(host)&p=\(Prefs.port)&t=\(token)&f=\(reg.fingerprint)&n=\(name)"
        let detail = tr("Mac: {0} · puerto {1}\nHuella del Mac: {2}\nVálido 5 minutos y 5 intentos. Funciona solo en la red local.", ips.joined(separator: ", "), Prefs.port, reg.fingerprint)
        return (payload, Base32.grouped(token), detail)
    }

    func refresh() {
        guard let o = Self.offer() else { return }
        image.image = Self.qr(o.payload)
        code.stringValue = o.code
        detail.stringValue = o.detail
        status.stringValue = ""
        status.textColor = .labelColor
        expiry?.invalidate()
        expiry = Timer.scheduledTimer(withTimeInterval: 300, repeats: false) { [weak self] _ in
            self?.status.stringValue = tr("Código caducado. Genera uno nuevo.")
            self?.image.image = nil
        }
    }

    func showPaired() {
        expiry?.invalidate()
        status.stringValue = tr("✓ Dispositivo emparejado")
        status.textColor = .systemGreen
        image.image = nil
        code.stringValue = "—"
        DispatchQueue.main.asyncAfter(deadline: .now() + 2.5) { [weak self] in self?.window.close() }
    }

    static func qr(_ s: String, scale: CGFloat = 10) -> NSImage? {
        guard let f = CIFilter(name: "CIQRCodeGenerator") else { return nil }
        f.setValue(Data(s.utf8), forKey: "inputMessage")
        f.setValue("M", forKey: "inputCorrectionLevel")
        guard let out = f.outputImage?.transformed(by: CGAffineTransform(scaleX: scale, y: scale)) else { return nil }
        let rep = NSCIImageRep(ciImage: out)
        let img = NSImage(size: rep.size); img.addRepresentation(rep)
        return img
    }
}

enum NetInfo {
    static func localIPv4() -> [String] {
        var out: [String] = []
        var ifa: UnsafeMutablePointer<ifaddrs>?
        guard getifaddrs(&ifa) == 0, let first = ifa else { return [] }
        defer { freeifaddrs(ifa) }
        for p in sequence(first: first, next: { $0.pointee.ifa_next }) {
            let i = p.pointee
            guard let sa = i.ifa_addr, sa.pointee.sa_family == UInt8(AF_INET) else { continue }
            let name = String(cString: i.ifa_name)
            guard name.hasPrefix("en") || name.hasPrefix("bridge") else { continue }
            var host = [CChar](repeating: 0, count: Int(NI_MAXHOST))
            if getnameinfo(sa, socklen_t(sa.pointee.sa_len), &host, socklen_t(host.count), nil, 0, NI_NUMERICHOST) == 0 {
                let s = String(cString: host)
                if !s.hasPrefix("169.254") { out.append(s) }
            }
        }
        return out
    }
}

// Uso por terminal (sin interfaz): NCIDockHelper --install-hooks|--uninstall-hooks|--hook-status [claude|codex|all]
let cli = CommandLine.arguments
// Capturas del asistente con datos de ejemplo (sin Llavero ni cambios en la configuración): `--wizard-snapshot <carpeta>`.
if cli.count > 2, cli[1] == "--wizard-snapshot" {
    _ = NSApplication.shared
    I18n.shared.load(directory: URL(fileURLWithPath: "i18n/lang"))
    I18n.shared.selectMac(chosen: cli.count > 3 ? cli[3] : "es")
    let w = SetupWizard.shared
    w.offerProvider = { ("ncidock://pair?v=1&h=192.168.1.20&p=47420&t=ABCDEFGHIJKLMNOP&f=0000&n=MacBook", "ABCD-EFGH-IJKL-MNOP", "") }
    w.ownerCheck = { _, done in done(true) }
    w.downloadURL = "https://github.com/ejemplo/ncidock/releases/latest/download/NCI-Dock-android.apk"
    for i in 0..<6 {
        if i == 2 { w.isPaired = { false }; w.showCodeForSnapshot() }
        if i == 5 { w.isPaired = { true } }
        guard let img = w.snapshot(page: i), let tiff = img.tiffRepresentation, let png = NSBitmapImageRep(data: tiff)?.representation(using: .png, properties: [:]) else { continue }
        try? png.write(to: URL(fileURLWithPath: cli[2]).appendingPathComponent("wizard-\(i).png"))
    }
    exit(0)
}
// Prueba de actualizaciones de punta a punta contra un servidor local: busca, descarga y verifica. No abre ventanas.
if cli.count > 2, cli[1] == "--update-selftest" {
    let up = Updater.shared; up.headless = true; up.overrideURL = cli[2]
    func wait(_ done: @escaping () -> Bool) { let end = Date().addingTimeInterval(60); while !done() && Date() < end { RunLoop.main.run(until: Date().addingTimeInterval(0.2)) } }
    up.check(); wait { up.state != .checking && up.state != .idle }
    print("tras buscar: \(up.state)")
    if case .available = up.state { up.download(); wait { if case .downloading = up.state { return false }; return true }; print("tras descargar: \(up.state)") }
    if case .downloaded(_, let f) = up.state { print("archivo: \(f.path) bytes=\((try? FileManager.default.attributesOfItem(atPath: f.path)[.size]) ?? "?")"); exit(0) }
    exit(up.state == .upToDate ? 3 : 1)
}
// Diagnóstico local de las lecturas que se envían al dock (no usa el Llavero ni la red).
if cli.count > 1, cli[1] == "--diag" {
    SystemSampler.shared.sample(cpu: 0); Thread.sleep(forTimeInterval: 1.2); SystemSampler.shared.sample(cpu: 0)
    Controls.refresh()
    let e = JSONEncoder(); e.outputFormatting = [.sortedKeys]
    print("system=" + String(decoding: (try? e.encode(SystemSampler.shared.info)) ?? Data(), as: UTF8.self))
    print("controls=" + String(decoding: (try? e.encode(Controls.state)) ?? Data(), as: UTF8.self))
    print("atajos=\(ActionBoard.availableShortcuts().count)")
    exit(0)
}
if cli.count > 1, cli[1].hasPrefix("--") {
    if let res = Bundle.main.resourceURL { I18n.shared.load(directory: res.appendingPathComponent("lang")) }
    I18n.shared.selectMac(chosen: Prefs.language)
    let target = cli.count > 2 ? cli[2] : "all"
    do {
        switch cli[1] {
        case "--install-hooks":
            if target != "codex" { try HookInstaller.installClaude(); print(tr("Claude Code: hooks instalados en {0}", HookInstaller.claudeSettings.path)) }
            if target != "claude" { try HookInstaller.installCodex(); print(tr("Codex: hooks instalados en {0}. Confírmalos en Codex › Ajustes › Hooks.", HookInstaller.codexHooks.path)) }
        case "--uninstall-hooks":
            if target != "codex" { try HookInstaller.uninstallClaude(); print(tr("Claude Code: hooks retirados")) }
            if target != "claude" { try HookInstaller.uninstallCodex(); print(tr("Codex: hooks retirados")) }
        case "--hook-status":
            let st = HookInstaller.status(); print("claude=\(st.claude) codex=\(st.codex)")
        default:
            print(tr("Opción desconocida")); exit(2)
        }
        print(tr("Copias de seguridad: {0}", HookIPC.supportDir.appendingPathComponent("backups").path))
        exit(0)
    } catch { print(tr("Error: {0}", error.localizedDescription)); exit(1) }
}

let app = NSApplication.shared
let delegate = AppDelegate()
app.delegate = delegate
app.setActivationPolicy(.accessory)
app.run()
