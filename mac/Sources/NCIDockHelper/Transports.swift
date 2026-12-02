import Foundation
import Network
import IOBluetooth
import DockCore

/// Un canal de bytes hacia un teléfono. El protocolo (saludo, cifrado, comandos) es el mismo en todos.
protocol ByteLink: AnyObject {
    var name: String { get }                 // wifi | usb | bluetooth
    var allowsPairing: Bool { get }
    var onData: ((Data) -> Void)? { get set }
    var onClose: (() -> Void)? { get set }
    func start()
    func send(_ data: Data)
    func cancel()
}

/// TCP: Wi‑Fi/Ethernet de la red local, o cable USB (llega por 127.0.0.1 gracias a `adb reverse`).
final class TCPLink: ByteLink {
    private let conn: NWConnection
    let name: String
    let allowsPairing = true
    var onData: ((Data) -> Void)?
    var onClose: (() -> Void)?

    init(_ conn: NWConnection, loopback: Bool) { self.conn = conn; name = loopback ? "usb" : "wifi" }

    func start() {
        conn.stateUpdateHandler = { [weak self] st in
            DispatchQueue.main.async {
                switch st { case .failed, .cancelled: self?.onClose?(); default: break }
            }
        }
        conn.start(queue: .main)
        receive()
    }

    private func receive() {
        conn.receive(minimumIncompleteLength: 1, maximumLength: 65_536) { [weak self] data, _, done, err in
            guard let self else { return }
            if let data, !data.isEmpty { self.onData?(data) }
            if done || err != nil { self.onClose?(); return }
            self.receive()
        }
    }

    func send(_ data: Data) { conn.send(content: data, completion: .contentProcessed { _ in }) }
    func cancel() { conn.cancel() }
}

/// Canal RFCOMM entrante. Las escrituras van en una cola propia para no frenar la interfaz.
final class BluetoothLink: NSObject, ByteLink, IOBluetoothRFCOMMChannelDelegate {
    private let channel: IOBluetoothRFCOMMChannel
    private let writeQueue = DispatchQueue(label: "ncidock.bt.write")
    private var closed = false
    let name = "bluetooth"
    let allowsPairing = false    // se empareja por Wi‑Fi o cable; Bluetooth solo transporta
    var onData: ((Data) -> Void)?
    var onClose: (() -> Void)?

    init(_ channel: IOBluetoothRFCOMMChannel) { self.channel = channel }

    func start() { channel.setDelegate(self) }

    func send(_ data: Data) {
        writeQueue.async { [weak self] in
            guard let self, !self.closed else { return }
            let mtu = max(23, Int(self.channel.getMTU()))
            var offset = 0
            var bytes = [UInt8](data)
            while offset < bytes.count {
                let n = min(mtu, bytes.count - offset)
                let result = bytes.withUnsafeMutableBytes { p in
                    self.channel.writeSync(p.baseAddress! + offset, length: UInt16(n))
                }
                if result != kIOReturnSuccess { DispatchQueue.main.async { self.finish() }; return }
                offset += n
            }
        }
    }

    func cancel() { channel.close(); finish() }

    private func finish() {
        if closed { return }
        closed = true
        onClose?()
    }

    func rfcommChannelData(_ rfcommChannel: IOBluetoothRFCOMMChannel!, data dataPointer: UnsafeMutableRawPointer!, length dataLength: Int) {
        let d = Data(bytes: dataPointer, count: dataLength)
        DispatchQueue.main.async { [weak self] in self?.onData?(d) }
    }

    func rfcommChannelClosed(_ rfcommChannel: IOBluetoothRFCOMMChannel!) {
        DispatchQueue.main.async { [weak self] in self?.finish() }
    }
}

/// Publica el servicio «NCI Dock» por Bluetooth clásico. Solo admite dispositivos ya vinculados en macOS.
final class BluetoothServer: NSObject {
    static let shared = BluetoothServer()
    /// UUID propio de NCI Dock (debe coincidir con la app Android).
    static let uuidBytes: [UInt8] = [0x6E, 0x43, 0x49, 0x2D, 0x44, 0x6F, 0x63, 0x6B, 0x80, 0x00, 0x4E, 0x43, 0x49, 0x44, 0x4F, 0x43]
    private var record: IOBluetoothSDPServiceRecord?
    private var observer: IOBluetoothUserNotification?
    private(set) var status = trMark("apagado")

    func start() {
        guard record == nil else { return }
        let uuid: IOBluetoothSDPUUID = IOBluetoothSDPUUID(data: Data(Self.uuidBytes))
        let channelElement: [String: Any] = ["DataElementType": 1, "DataElementSize": 1, "DataElementValue": 15]
        let dict: [String: Any] = [
            "0001 - ServiceClassIDList": [uuid],
            "0004 - ProtocolDescriptorList": [[IOBluetoothSDPUUID(uuid16: 0x0100)], [IOBluetoothSDPUUID(uuid16: 0x0003), channelElement]],
            "0100 - ServiceName*": "NCI Dock",
        ]
        guard let rec = IOBluetoothSDPServiceRecord.publishedServiceRecord(with: dict) else {
            status = trMark("no se pudo publicar (¿Bluetooth apagado o sin permiso?)"); Log.info("bt publish failed"); return
        }
        var channelID: BluetoothRFCOMMChannelID = 0
        guard rec.getRFCOMMChannelID(&channelID) == kIOReturnSuccess else { status = trMark("sin canal"); rec.remove(); return }
        record = rec
        observer = IOBluetoothRFCOMMChannel.register(forChannelOpenNotifications: self, selector: #selector(opened(_:channel:)),
                                                     withChannelID: channelID, direction: kIOBluetoothUserNotificationChannelDirectionIncoming)
        status = trMark("esperando al teléfono")
        Log.info("bt listening channel=\(channelID)")
    }

    func stop() {
        observer?.unregister(); observer = nil
        record?.remove(); record = nil
        status = trMark("apagado")
    }

    @objc private func opened(_ note: IOBluetoothUserNotification, channel: IOBluetoothRFCOMMChannel) {
        DispatchQueue.main.async {
            guard Prefs.bluetoothEnabled, channel.getDevice()?.isPaired() == true else { channel.close(); return }
            Log.info("bt channel opened")
            DockServer.shared.accept(link: BluetoothLink(channel))
        }
    }
}

/// Conexión por cable: crea el túnel `adb reverse` en los teléfonos autorizados por USB.
/// El tráfico sigue cifrado y autenticado igual que por Wi‑Fi.
final class USBBridge {
    static let shared = USBBridge()
    private var timer: Timer?
    private let queue = DispatchQueue(label: "ncidock.adb")
    private(set) var status = trMark("sin teléfono por cable")
    private var busy = false

    static var adbPath: String? {
        let home = NSHomeDirectory()
        return ["\(home)/Library/Android/sdk/platform-tools/adb", "/usr/local/bin/adb", "/opt/homebrew/bin/adb"]
            .first { FileManager.default.isExecutableFile(atPath: $0) }
    }

    func start() {
        timer?.invalidate()
        timer = Timer.scheduledTimer(withTimeInterval: 6, repeats: true) { [weak self] _ in self?.tick() }
        tick()
    }

    private func run(_ path: String, _ args: [String]) -> String? {
        let p = Process(), pipe = Pipe()
        p.executableURL = URL(fileURLWithPath: path); p.arguments = args
        p.standardOutput = pipe; p.standardError = FileHandle.nullDevice
        guard (try? p.run()) != nil else { return nil }
        let killer = DispatchWorkItem { if p.isRunning { p.terminate() } }
        DispatchQueue.global().asyncAfter(deadline: .now() + 8, execute: killer)
        let data = pipe.fileHandleForReading.readDataToEndOfFile()
        p.waitUntilExit(); killer.cancel()
        return String(decoding: data, as: UTF8.self)
    }

    private func set(_ s: String) {
        DispatchQueue.main.async { if self.status != s { self.status = s; Log.info("usb \(s)") } }
    }

    private func tick() {
        guard Prefs.usbEnabled, !busy else { return }
        guard let adb = Self.adbPath else { set(trMark("falta adb en este Mac")); return }
        busy = true
        let port = Prefs.port
        queue.async {
            defer { DispatchQueue.main.async { self.busy = false } }
            let lines = (self.run(adb, ["devices", "-l"]) ?? "").split(separator: "\n").dropFirst()
            // Solo teléfonos físicos conectados por USB y autorizados en el propio teléfono.
            let serials = lines.filter { $0.contains(" usb:") && $0.contains(" device ") }.compactMap { $0.split(separator: " ").first.map(String.init) }
            if serials.isEmpty {
                self.set(lines.contains { $0.contains("unauthorized") } ? trMark("autoriza la depuración USB en el teléfono") : trMark("sin teléfono por cable"))
                return
            }
            var ready = 0
            for s in serials {
                let current = self.run(adb, ["-s", s, "reverse", "--list"]) ?? ""
                if !current.contains("tcp:\(port)") { _ = self.run(adb, ["-s", s, "reverse", "tcp:\(port)", "tcp:\(port)"]) }
                if (self.run(adb, ["-s", s, "reverse", "--list"]) ?? "").contains("tcp:\(port)") { ready += 1 }
            }
            self.set(ready > 0 ? trMark("cable listo") : trMark("no se pudo crear el túnel por cable"))
        }
    }

    /// Retira los túneles al desactivar la función.
    func removeTunnels() {
        guard let adb = Self.adbPath else { return }
        let port = Prefs.port
        queue.async {
            for line in (self.run(adb, ["devices", "-l"]) ?? "").split(separator: "\n").dropFirst() where line.contains(" usb:") {
                if let s = line.split(separator: " ").first { _ = self.run(adb, ["-s", String(s), "reverse", "--remove", "tcp:\(port)"]) }
            }
            self.set(trMark("desactivado"))
        }
    }
}
