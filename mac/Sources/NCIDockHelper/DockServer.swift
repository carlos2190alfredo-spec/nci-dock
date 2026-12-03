import Foundation
import Network
import CryptoKit
import DockCore

/// Servidor LAN (TCP + Bonjour `_ncidock._tcp`). Solo red local: no abre puertos en el router
/// ni usa servicios externos. Todas las tramas posteriores al saludo van cifradas (AES‑GCM).
final class DockServer {
    static let shared = DockServer()
    private var listener: NWListener?
    private var conns: [ObjectIdentifier: Peer] = [:]
    var onPeersChanged: (() -> Void)?
    private(set) var lastSyncAt: Double?
    private(set) var listenError: String?

    var connectedDevices: [String] { Array(Set(conns.values.compactMap { $0.authenticated ? $0.deviceId : nil })) }

    func start() {
        do {
            let params = NWParameters.tcp
            params.allowLocalEndpointReuse = true
            if let tcp = params.defaultProtocolStack.transportProtocol as? NWProtocolTCP.Options {
                tcp.enableKeepalive = true; tcp.keepaliveIdle = 20; tcp.noDelay = true
            }
            let l = try NWListener(using: params, on: NWEndpoint.Port(rawValue: Prefs.port)!)
            l.service = NWListener.Service(name: Host.current().localizedName ?? "Mac", type: Wire.serviceType)
            l.stateUpdateHandler = { [weak self] st in
                DispatchQueue.main.async {
                    switch st {
                    case .ready: self?.listenError = nil; Log.info("listener ready port=\(Prefs.port)")
                    case .failed(let e): self?.listenError = "\(e)"; Log.info("listener failed \(e)")
                        DispatchQueue.main.asyncAfter(deadline: .now() + 5) { self?.restart() }
                    default: break
                    }
                    self?.onPeersChanged?()
                }
            }
            l.newConnectionHandler = { [weak self] c in DispatchQueue.main.async { self?.accept(c) } }
            l.start(queue: .main)
            listener = l
        } catch {
            listenError = "\(error)"
            Log.info("listener error \(error)")
        }
    }

    func restart() { listener?.cancel(); listener = nil; start() }

    private func accept(_ c: NWConnection) {
        // Rechazar orígenes que no sean de red local (defensa adicional).
        var loopback = false
        if case let .hostPort(host, _) = c.endpoint {
            if !Self.isLocal(host) { c.cancel(); return }
            loopback = Self.isLoopback(host)
        }
        accept(link: TCPLink(c, loopback: loopback))
    }

    /// Tope de conexiones que aún no demostraron nada: un equipo de la red no puede agotar descriptores ni memoria abriendo miles.
    static let maxUnauthenticated = 24

    func accept(link: ByteLink) {
        if conns.values.filter({ !$0.authenticated }).count >= Self.maxUnauthenticated {
            Log.info("too many unauthenticated connections: rejected")
            link.cancel(); return
        }
        let p = Peer(link: link, server: self)
        conns[ObjectIdentifier(p)] = p
        p.start()
    }

    static func isLoopback(_ h: NWEndpoint.Host) -> Bool {
        switch h {
        case .ipv4(let a): return [UInt8](a.rawValue)[0] == 127
        case .ipv6(let a): return a.isLoopback || (a.asIPv4.map { [UInt8]($0.rawValue)[0] == 127 } ?? false)
        default: return false
        }
    }

    /// Medios por los que hay ahora un dock autenticado.
    var activeTransports: [String] { Array(Set(conns.values.filter { $0.authenticated }.map { $0.link.name })).sorted() }

    static func isLocal(_ h: NWEndpoint.Host) -> Bool {
        switch h {
        case .ipv4(let a):
            let b = [UInt8](a.rawValue)
            return b[0] == 10 || b[0] == 127 || (b[0] == 172 && (16...31).contains(b[1])) || (b[0] == 192 && b[1] == 168) || (b[0] == 169 && b[1] == 254)
        case .ipv6(let a):
            let b = [UInt8](a.rawValue)
            return a.isLoopback || (b[0] == 0xfe && (b[1] & 0xc0) == 0x80) || (b[0] & 0xfe) == 0xfc || a.asIPv4.map { isLocal(.ipv4($0)) } ?? false
        default: return true
        }
    }

    fileprivate func remove(_ p: Peer) {
        conns.removeValue(forKey: ObjectIdentifier(p))
        onPeersChanged?()
    }

    fileprivate func authenticated(_ p: Peer) { onPeersChanged?() }

    func broadcastSnapshot() {
        enforceTrust() // nada sale hacia un teléfono cuyo permiso acaba de vencer
        let snap = DockStore.shared.snapshot()
        var m = ServerMessage(type: "snapshot"); m.snapshot = snap
        guard let data = try? Wire.encoder.encode(m) else { return }
        var any = false
        for p in conns.values where p.authenticated { p.sendEncrypted(data); any = true }
        if any { lastSyncAt = now(); onPeersChanged?() }
    }

    func broadcast(_ m: ServerMessage) {
        enforceTrust()
        guard let data = try? Wire.encoder.encode(m) else { return }
        for p in conns.values where p.authenticated { p.sendEncrypted(data) }
    }

    /// Corta las sesiones abiertas cuyo permiso acaba de vencer.
    func enforceTrust() {
        for p in conns.values where p.authenticated {
            if let id = p.deviceId, DeviceRegistry.shared.devices[id]?.isTrusted != true { p.expire() }
        }
    }

    func disconnect(device id: String) {
        for p in conns.values where p.deviceId == id { p.close("revoked") }
    }

    fileprivate func markSynced() { lastSyncAt = now() }
}

private final class Peer {
    enum Phase { case initial, pairing(k: Data, devPub: Data, name: String, model: String), session, closing, closed }
    let link: ByteLink
    weak var server: DockServer?
    var phase: Phase = .initial
    var deviceId: String?
    var authenticated = false
    var sealer: FrameSealer?
    var opener: FrameOpener?
    var lastRx = now()
    var watchdog: Timer?
    private var buffer = Data()
    private var connectedAt = now()

    init(link: ByteLink, server: DockServer) { self.link = link; self.server = server }

    func start() {
        link.onData = { [weak self] d in self?.ingest(d) }
        link.onClose = { [weak self] in self?.teardown() }
        link.start()
        // Sin autenticación en 10 s, o sin tráfico en 50 s => cerrar.
        watchdog = Timer.scheduledTimer(withTimeInterval: 5, repeats: true) { [weak self] _ in
            guard let self else { return }
            let idle = now() - self.lastRx
            if (!self.authenticated && idle > 10) || idle > 50 { self.close("timeout") }
        }
    }

    /// Reensambla tramas: 4 bytes de longitud (big endian) + cuerpo.
    private func ingest(_ data: Data) {
        if case .closed = phase { return }
        buffer.append(data)
        while buffer.count >= 4 {
            let len = buffer.prefix(4).reduce(0) { ($0 << 8) | Int($1) }
            // Antes de autenticarse solo caben los mensajes pequeños del saludo.
            let limit = authenticated ? Wire.maxFrame : 8 * 1024
            guard len > 0, len <= limit else { close("bad length"); return }
            guard buffer.count >= 4 + len else { return }
            let body = Data(buffer.dropFirst(4).prefix(len))
            buffer = Data(buffer.dropFirst(4 + len))
            lastRx = now()
            handle(body)
            if case .closed = phase { return }
        }
    }

    private func sendRaw(_ d: Data) {
        var len = UInt32(d.count).bigEndian
        link.send(Data(bytes: &len, count: 4) + d)
    }

    private func sendJSON(_ o: [String: Any]) {
        if let d = try? JSONSerialization.data(withJSONObject: o) { sendRaw(d) }
    }

    /// Avisa (cifrado) de que el permiso venció, ofrece renovarlo en el Mac y cierra.
    func expire() {
        var m = ServerMessage(type: "expired")
        m.message = trd("El permiso de 5 días venció. Autorízalo en el Mac.")
        if let d = try? Wire.encoder.encode(m) { sendEncrypted(d) }
        let id = deviceId
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.4) { [weak self] in
            self?.close("trust expired")
            if let id { TrustRenewal.shared.offer(id) }
        }
        authenticated = false
        phase = .closing
    }

    func sendEncrypted(_ plaintext: Data) {
        if case .closed = phase { return }
        guard let sealer, let f = try? sealer.seal(plaintext) else { return }
        sendRaw(f)
    }

    func close(_ why: String) {
        if case .closed = phase { return }
        if why != "eof" { Log.info("peer closed: \(why)") }
        teardown()
    }

    private var tornDown = false

    /// Único final de una conexión, venga de donde venga. Siempre se cancela el canal: sin esto, cada cierre
    /// iniciado por el teléfono dejaba el socket retenido hasta salir de la app.
    private func teardown() {
        guard !tornDown else { return } // cancelar vuelve a avisar del cierre
        tornDown = true
        watchdog?.invalidate(); watchdog = nil
        phase = .closed
        link.onData = nil; link.onClose = nil
        link.cancel()
        if authenticated { Log.info("device disconnected via=\(link.name) after=\(Int(now() - connectedAt))s") }
        server?.remove(self)
    }

    private func handle(_ body: Data) {
        switch phase {
        case .initial: handleHandshake(body)
        case .pairing(let k, let devPub, let name, let model): handlePairConfirm(body, k: k, devPub: devPub, name: name, model: model)
        case .session: handleEncrypted(body)
        case .closing, .closed: break
        }
    }

    // MARK: saludo / emparejamiento

    private func handleHandshake(_ body: Data) {
        guard let o = try? JSONSerialization.jsonObject(with: body) as? [String: Any], let type = o["type"] as? String else {
            close("bad hello"); return
        }
        let reg = DeviceRegistry.shared
        // Para que los avisos del saludo (revocado, vencido, código erróneo) salgan en el idioma del teléfono.
        if let l = o["lang"] as? String { I18n.shared.selectDock(String(l.prefix(8))) }
        switch type {
        case "pair":
            guard link.allowsPairing else { close("pairing not allowed on this link"); return }
            guard let devPubB64 = o["devicePub"] as? String, let devPub = Data(base64Encoded: devPubB64),
                  let ncB64 = o["nc"] as? String, let nc = Data(base64Encoded: ncB64), nc.count == 16 else { close("bad pair"); return }
            guard let token = reg.currentToken() else {
                sendJSON(["type": "error", "code": "no_offer", "message": trd("No hay un código de emparejamiento vigente en el Mac.")])
                close("no offer"); return
            }
            let ns = DockCrypto.randomBytes(16)
            guard let shared = try? DockCrypto.ecdh(privateKey: reg.identity, peerX963: devPub) else { close("bad key"); return }
            let k = DockCrypto.pairingKey(shared: shared, token: token, nc: nc, ns: ns)
            let name = (o["name"] as? String ?? "Android").truncated(60)
            let model = (o["model"] as? String ?? "").truncated(60)
            phase = .pairing(k: k, devPub: devPub, name: name, model: model)
            sendJSON(["type": "pair_challenge", "macPub": reg.publicKey.base64EncodedString(), "ns": ns.base64EncodedString(),
                      "macName": Host.current().localizedName ?? "Mac"])
        case "hello":
            guard let id = o["deviceId"] as? String, let ncB64 = o["nc"] as? String, let nc = Data(base64Encoded: ncB64), nc.count == 16 else {
                close("bad hello"); return
            }
            guard let dev = reg.devices[id] else {
                sendJSON(["type": "error", "code": "revoked", "message": trd("Este dispositivo no está autorizado en el Mac. Empareja de nuevo.")])
                close("unknown device"); return
            }
            let ns = DockCrypto.randomBytes(16)
            let keys = DockCrypto.sessionKeys(deviceKey: dev.key, nc: nc, ns: ns)
            opener = FrameOpener(key: keys.c2s)
            sealer = FrameSealer(key: keys.s2c)
            deviceId = id
            phase = .session
            sendJSON(["type": "hello_challenge", "ns": ns.base64EncodedString()])
        default:
            close("unexpected")
        }
    }

    private func handlePairConfirm(_ body: Data, k: Data, devPub: Data, name: String, model: String) {
        guard let o = try? JSONSerialization.jsonObject(with: body) as? [String: Any], o["type"] as? String == "pair_confirm",
              let cmB64 = o["cm"] as? String, let cm = Data(base64Encoded: cmB64) else { close("bad confirm"); return }
        let reg = DeviceRegistry.shared
        let expected = DockCrypto.hmac(key: k, Data("client".utf8), devPub, reg.publicKey)
        guard DockCrypto.constantTimeEqual(cm, expected) else {
            reg.recordFailedAttempt()
            sendJSON(["type": "error", "code": "bad_code", "message": trd("El código no coincide.")])
            close("pair mac mismatch"); return
        }
        let id = DockCrypto.randomBytes(12).map { String(format: "%02x", $0) }.joined()
        let dk = DockCrypto.deviceKey(pairingKey: k)
        reg.add(PairedDevice(id: id, name: name, model: model, key: dk, pairedAt: now(), lastSeen: nil))
        let sm = DockCrypto.hmac(key: k, Data("server".utf8), devPub, reg.publicKey)
        sendJSON(["type": "pair_ok", "deviceId": id, "sm": sm.base64EncodedString()])
        NotificationCenter.default.post(name: .ncidockPaired, object: nil)
        server?.onPeersChanged?()
        DispatchQueue.main.asyncAfter(deadline: .now() + 0.5) { [weak self] in self?.close("paired") }
    }

    // MARK: sesión cifrada

    private func handleEncrypted(_ body: Data) {
        guard let opener, let pt = try? opener.open(body) else { close("decrypt failed"); return }
        // La trama demuestra que el teléfono tiene la clave. Sin permiso vigente no recibe datos ni ejecuta nada.
        guard let id = deviceId, let device = DeviceRegistry.shared.devices[id] else { close("unknown device"); return }
        guard device.isTrusted else { expire(); return }
        if !authenticated {
            authenticated = true
            connectedAt = now()
            if let id = deviceId { DeviceRegistry.shared.touch(id) }
            Log.info("device connected id=\((deviceId ?? "").prefix(8)) via=\(link.name)")
            server?.authenticated(self)
        }
        guard let cmd = try? Wire.decoder.decode(ClientCommand.self, from: pt) else { return }
        Commands.handle(cmd) { [weak self] reply in
            guard let self, let d = try? Wire.encoder.encode(reply) else { return }
            self.sendEncrypted(d)
            if reply.type == "snapshot" { self.server?.markSynced(); self.server?.onPeersChanged?() }
        }
    }
}

extension Notification.Name { static let ncidockPaired = Notification.Name("ncidockPaired") }

/// Lista cerrada de comandos del teléfono. Cualquier otro tipo se ignora.
enum Commands {
    static func handle(_ c: ClientCommand, reply: @escaping (ServerMessage) -> Void) {
        switch c.type {
        case "snapshot":
            if let l = c.lang { I18n.shared.selectDock(String(l.prefix(8))); Prefs.phoneLanguage = String(l.prefix(8)) }
            // Tras reconectar: lectura fresca de métricas antes de presentarlas como vigentes.
            MetricsService.shared.sampleNow()
            MediaService.shared.refresh()
            UsageService.shared.refreshIfStale()
            AudioNow.refresh()
            if let v = c.appVersion, v.range(of: #"^[0-9A-Za-z.\-]{1,24}$"#, options: .regularExpression) != nil { PhoneUpdater.phoneVersion = v }
            ContextControls.shared.refresh()
            var m = ServerMessage(type: "snapshot"); m.snapshot = DockStore.shared.snapshot()
            reply(m)
        case "history":
            var m = ServerMessage(type: "history"); m.history = DecisionHistory.shared.recent
            reply(m)
        case "context":
            guard let profile = c.appKey, let button = c.op else { return }
            if let why = ContextControls.shared.press(profileId: profile, buttonId: button) {
                var m = ServerMessage(type: "ack"); m.ok = false; m.message = why; reply(m)
            }
        case "join":
            let r = CalendarService.shared.join()
            var m = ServerMessage(type: "ack"); m.ok = r.0; m.message = r.1; reply(m)
        case "ping":
            reply(ServerMessage(type: "pong"))
        case "answer":
            guard let id = c.requestId, let answers = c.answers else { return }
            var m = ServerMessage(type: "ack"); m.requestId = id
            switch AgentHub.shared.answer(requestId: id, answers: answers, via: "dock") {
            case .sent: m.ok = true; m.message = trd("Respuesta entregada a Claude")
            case .notDecidable: m.ok = false; m.message = trd("Esta pregunta ya no admite respuesta desde el dock. Contesta en la app.")
            case .notFound: m.ok = false; m.message = trd("La pregunta ya fue resuelta.")
            }
            reply(m)
        case "decision":
            guard let id = c.requestId, let d = c.decision, d == "allow" || d == "deny" else { return }
            var m = ServerMessage(type: "ack"); m.requestId = id
            if let mode = c.mode, d == "allow", !ClaudeModes.isAllowed(mode, bypassEnabled: Prefs.allowBypass) {
                m.ok = false; m.message = trd("Ese modo no está habilitado en el Mac: no se aprobó nada"); reply(m); return
            }
            switch AgentHub.shared.decide(requestId: id, allow: d == "allow", mode: c.mode, via: "dock") {
            case .sent: m.ok = true; m.message = d == "allow" ? trd("Aprobación entregada al agente") : trd("Rechazo entregado al agente")
            case .notDecidable: m.ok = false; m.message = trd("Esta solicitud ya no admite respuesta desde el dock. Contesta en la app.")
            case .notFound: m.ok = false; m.message = trd("La solicitud ya fue resuelta.")
            }
            reply(m)
        case "open":
            guard let id = c.requestId, let r = DockStore.shared.request(id) else { return }
            let surface = DockStore.shared.agent(r.sessionKey)?.surface
            var m = ServerMessage(type: "ack"); m.requestId = id
            m.ok = OpenRouter.open(r, surface: surface)
            m.message = m.ok == true ? trd("Abierto en el Mac") : trd("No se pudo abrir la app")
            reply(m)
        case "timer":
            TimerService.shared.command(action: c.timerAction ?? "", id: c.timerId, minutes: c.minutes, label: c.label,
                                        alertOn: c.alertOn, origin: "dock")
        case "media":
            if c.mediaAction == "playpause" { MediaService.shared.playPause() }
        case "session":
            guard let a = c.agent.flatMap({ AgentKind(rawValue: $0) }), a != .chatgpt, let op = c.op else { return }
            SessionControl.shared.perform(agent: a, op: op) { ok, text in
                if !text.isEmpty { var m = ServerMessage(type: "ack"); m.ok = ok; m.message = text; reply(m) }
            }
        case "dismiss":
            // Solo limpia las listas del dock.
            switch c.op {
            case "agent":
                guard let key = c.actionId else { return }
                if let why = DockStore.shared.dismissAgent(key) {
                    var m = ServerMessage(type: "ack"); m.ok = false; m.message = why; reply(m)
                }
            case "notice":
                guard let id = c.actionId else { return }
                MacNotices.shared.remove(id)
            case "notices":
                MacNotices.shared.clear()
            default:
                break
            }
        case "lowpower":
            guard let level = c.level, level == 0 || level == 1 else { return }
            LowPower.set(level == 1) { ok, text in var m = ServerMessage(type: "ack"); m.ok = ok; m.message = text; reply(m) }
        case "keepawake":
            KeepAwake.shared.set(c.level == 1)
        case "usage":
            UsageService.shared.refresh()
        case "renew":
            // El teléfono solo puede PEDIR la ventana: hay que autenticarse en el Mac.
            if let id = DeviceRegistry.shared.current?.id {
                var m = ServerMessage(type: "ack"); m.ok = true; m.message = trd("Autoriza en el Mac con Touch ID o tu contraseña"); reply(m)
                TrustRenewal.shared.renew(id)
            }
        case "installed":
            var m = ServerMessage(type: "installed"); m.installed = InstalledApps.list(known: Set(c.known ?? []))
            reply(m)
        case "launch":
            guard let k = c.appKey else { return }
            InstalledApps.launch(k) { ok, text in var m = ServerMessage(type: "ack"); m.ok = ok; m.message = text; reply(m) }
        case "seek":
            AudioNow.seek(forward: c.op == "forward") { ok, text in
                if !ok { var m = ServerMessage(type: "ack"); m.ok = false; m.message = text; reply(m) }
            }
        case "power":
            guard let op = c.op else { return }
            Power.perform(op) { ok, text in var m = ServerMessage(type: "ack"); m.ok = ok; m.message = text; reply(m) }
        case "skip":
            guard let kind = c.op else { return }
            BrowserSkip.shared.press(kind) { ok, text in var m = ServerMessage(type: "ack"); m.ok = ok; m.message = text; reply(m) }
        case "mediakey":
            guard let k = c.key else { return }
            Log.info("mediakey \(k.truncated(10))")
            if k == "next" || k == "prev" {
                let handled = AudioNow.youtubeStep(next: k == "next") { ok, text in var m = ServerMessage(type: "ack"); m.ok = ok; m.message = text; reply(m) }
                if handled { return }
                // En Netflix, «siguiente» usa su botón de siguiente episodio cuando está a la vista.
                if k == "next", BrowserSkip.shared.available.contains(where: { $0.kind == "next" }) {
                    BrowserSkip.shared.press("next") { ok, text in var m = ServerMessage(type: "ack"); m.ok = ok; m.message = text; reply(m) }
                    return
                }
            }
            // El estado de reproducción se vuelve a leer enseguida para que el dock lo refleje al momento.
            for delay in [0.35, 1.2, 3.0] {
                DispatchQueue.main.asyncAfter(deadline: .now() + delay) { if AudioNow.refresh() { DockStore.shared.changed() } }
            }
            if !Controls.press(k) {
                var m = ServerMessage(type: "ack"); m.ok = false
                m.message = trd("Activa «Teclas multimedia» en el menú de NCI Dock del Mac")
                reply(m)
            }
        case "volume":
            if let l = c.level { Controls.setVolume(l) }
        case "mute":
            Controls.toggleOutputMute()
        case "apps":
            var m = ServerMessage(type: "apps"); m.apps = AppControl.list(known: Set(c.known ?? []))
            reply(m)
        case "appcmd":
            guard let pid = c.pid, let key = c.appKey, let op = c.op else { return }
            let r = AppControl.perform(pid: pid, key: key, op: op)
            var m = ServerMessage(type: "ack"); m.ok = r.0; m.message = r.1; reply(m)
            DispatchQueue.main.asyncAfter(deadline: .now() + 0.6) {
                var l = ServerMessage(type: "apps"); l.apps = AppControl.list(known: Set(c.known ?? [])); reply(l)
            }
        case "remote":
            if let why = RemoteControl.shared.handle(c) {
                var m = ServerMessage(type: "ack"); m.ok = false; m.message = why; reply(m)
            }
        case "action":
            guard let id = c.actionId else { return }
            ActionBoard.shared.run(id) { ok, text in
                var m = ServerMessage(type: "ack"); m.ok = ok; m.message = text; reply(m)
            }
        case "processes":
            var m = ServerMessage(type: "processes"); m.processes = MetricsService.shared.topProcesses()
            reply(m)
        default:
            break
        }
    }
}
