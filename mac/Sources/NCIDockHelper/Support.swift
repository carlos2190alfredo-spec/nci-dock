import Foundation
import Security
import CryptoKit
import DockCore

func now() -> Double { Date().timeIntervalSince1970 }

/// Registro local acotado (máx. ~256 KB, 1 rotación). Nunca registra tokens, claves,
/// contenido de notificaciones ni conversaciones: solo eventos operativos.
enum Log {
    private static let q = DispatchQueue(label: "ncidock.log")
    static var url: URL { HookIPC.supportDir.appendingPathComponent("ncidock.log") }

    static func info(_ msg: String) {
        let clean = msg.replacingOccurrences(of: "\n", with: " ").replacingOccurrences(of: "\r", with: " ")
        let line = "\(ISO8601DateFormatter().string(from: Date())) \(clean)\n"
        q.async {
            let fm = FileManager.default
            try? fm.createDirectory(at: HookIPC.supportDir, withIntermediateDirectories: true)
            if let attrs = try? fm.attributesOfItem(atPath: url.path), let size = attrs[.size] as? Int, size > 256_000 {
                let old = url.deletingPathExtension().appendingPathExtension("1.log")
                try? fm.removeItem(at: old)
                try? fm.moveItem(at: url, to: old)
            }
            if let h = try? FileHandle(forWritingTo: url) {
                h.seekToEndOfFile(); h.write(Data(line.utf8)); try? h.close()
            } else {
                try? Data(line.utf8).write(to: url)
                chmod(url.path, 0o600)
            }
        }
    }
}

/// Almacén en el Llavero de macOS (elementos genéricos del servicio com.nciautomation.dock).
enum Keychain {
    static let service = "com.nciautomation.dock"

    static func set(_ account: String, _ data: Data) {
        let q: [String: Any] = [kSecClass as String: kSecClassGenericPassword,
                                kSecAttrService as String: service,
                                kSecAttrAccount as String: account]
        // Actualizar conserva la lista de acceso del elemento; borrar y crear la reiniciaba.
        let updated = SecItemUpdate(q as CFDictionary, [kSecValueData as String: data] as CFDictionary)
        if updated == errSecSuccess { return }
        var add = q
        add[kSecValueData as String] = data
        add[kSecAttrAccessible as String] = kSecAttrAccessibleAfterFirstUnlockThisDeviceOnly
        let st = SecItemAdd(add as CFDictionary, nil)
        if st != errSecSuccess { Log.info("keychain set failed status=\(st) account=\(account.prefix(12))") }
    }

    static func get(_ account: String) -> Data? {
        let q: [String: Any] = [kSecClass as String: kSecClassGenericPassword,
                                kSecAttrService as String: service,
                                kSecAttrAccount as String: account,
                                kSecReturnData as String: true,
                                kSecMatchLimit as String: kSecMatchLimitOne]
        var out: CFTypeRef?
        return SecItemCopyMatching(q as CFDictionary, &out) == errSecSuccess ? out as? Data : nil
    }

    static func delete(_ account: String) {
        let q: [String: Any] = [kSecClass as String: kSecClassGenericPassword,
                                kSecAttrService as String: service,
                                kSecAttrAccount as String: account]
        SecItemDelete(q as CFDictionary)
    }
}

struct PairedDevice: Codable {
    var id: String
    var name: String
    var model: String
    var key: Data          // DK, 32 bytes. Solo en el Llavero.
    var pairedAt: Double
    var lastSeen: Double?
    var authorizedAt: Double? = nil
    var trustedUntil: Double? = nil

    var isTrusted: Bool { TrustPolicy.isValid(authorizedAt: authorizedAt, until: trustedUntil, now: now()) }
}

/// Identidad del Mac + dispositivos emparejados + tokens de un solo uso.
final class DeviceRegistry {
    static let shared = DeviceRegistry()
    private(set) var identity: P256.KeyAgreement.PrivateKey
    private(set) var devices: [String: PairedDevice] = [:]

    struct PairingOffer { let token: Data; let expiresAt: Double; var attempts: Int }
    private(set) var offer: PairingOffer?

    private init() {
        if let raw = Keychain.get("mac-identity"), let k = try? P256.KeyAgreement.PrivateKey(rawRepresentation: raw) {
            identity = k
        } else {
            identity = P256.KeyAgreement.PrivateKey()
            Keychain.set("mac-identity", identity.rawRepresentation)
        }
        if let d = Keychain.get("devices"), let list = try? JSONDecoder().decode([PairedDevice].self, from: d) {
            for x in list { devices[x.id] = x }
        }
        // Un solo teléfono de confianza: se conserva el usado más recientemente y se descartan los demás.
        var migrated = false
        if devices.count > 1, let keep = devices.values.max(by: { ($0.lastSeen ?? $0.pairedAt) < ($1.lastSeen ?? $1.pairedAt) }) {
            Log.info("single device: removed \(devices.count - 1) old credential(s)")
            devices = [keep.id: keep]; migrated = true
        }
        // Emparejados antes de que existiera el permiso temporal: su plazo empieza ahora.
        for (id, d) in devices where d.trustedUntil == nil && d.authorizedAt == nil {
            devices[id]?.authorizedAt = now(); devices[id]?.trustedUntil = TrustPolicy.expiry(from: now()); migrated = true
        }
        if migrated { persist() }
    }

    /// El único teléfono emparejado.
    var current: PairedDevice? { devices.values.first }

    /// Solo reduce permisos: no necesita autorización.
    func lockNow(_ id: String) {
        guard devices[id] != nil else { return }
        devices[id]?.trustedUntil = now()
        persist()
        Log.info("trust revoked by owner id=\(id.prefix(8))")
    }

    func authorize(_ id: String) {
        guard devices[id] != nil else { return }
        let t = now()
        devices[id]?.authorizedAt = t
        devices[id]?.trustedUntil = TrustPolicy.expiry(from: t)
        persist()
        Log.info("trust renewed id=\(id.prefix(8)) days=5")
    }

    var publicKey: Data { identity.publicKey.x963Representation }
    var fingerprint: String { DockCrypto.fingerprint(publicKey) }

    func newOffer(validFor seconds: Double = 300) -> PairingOffer {
        let o = PairingOffer(token: DockCrypto.randomBytes(10), expiresAt: now() + seconds, attempts: 0)
        offer = o
        return o
    }

    func cancelOffer() { offer = nil }

    static let maxFailedAttempts = 5

    /// Devuelve el token vigente. Abrir una conexión no gasta intentos (si no, cualquier equipo de la red los agotaría sin saber el código).
    func currentToken() -> Data? {
        guard let o = offer, o.expiresAt > now(), o.attempts < Self.maxFailedAttempts else { offer = nil; return nil }
        return o.token
    }

    /// Cuenta una prueba de código fallida; al llegar al máximo la oferta se anula y hay que mostrar otro código.
    func recordFailedAttempt() {
        guard var o = offer else { return }
        o.attempts += 1
        offer = o.attempts >= Self.maxFailedAttempts ? nil : o
    }

    /// Emparejar exige antes la autorización del propietario; el teléfono nuevo sustituye al anterior.
    func add(_ dev: PairedDevice) {
        var dev = dev
        dev.authorizedAt = now(); dev.trustedUntil = TrustPolicy.expiry(from: now())
        for old in devices.keys where old != dev.id {
            Log.info("single device: replaced id=\(old.prefix(8))")
            DockServer.shared.disconnect(device: old)
        }
        devices = [:]
        devices[dev.id] = dev
        offer = nil
        persist()
        Log.info("device paired id=\(dev.id.prefix(8)) model=\(dev.model)")
    }

    func revoke(_ id: String) {
        devices.removeValue(forKey: id)
        persist()
        Log.info("device revoked id=\(id.prefix(8))")
    }

    func touch(_ id: String) {
        devices[id]?.lastSeen = now(); seenDirty = true
    }

    private var seenDirty = false
    /// La hora de último uso se guarda como mucho cada hora: escribir en el Llavero cada minuto no aporta nada.
    private var lastSeenSavedAt = 0.0
    func persistLastSeen() {
        guard seenDirty, now() - lastSeenSavedAt > 3600 else { return }
        seenDirty = false; lastSeenSavedAt = now(); persist()
    }

    private func persist() {
        let list = Array(devices.values)
        if let d = try? JSONEncoder().encode(list) { Keychain.set("devices", d) }
    }
}

/// Preferencias no secretas.
enum Prefs {
    static let d = UserDefaults.standard
    static var codexHoldWhenIdle: Bool {
        get { d.object(forKey: "codexHoldWhenIdle") as? Bool ?? true }
        set { d.set(newValue, forKey: "codexHoldWhenIdle") }
    }
    static var codexHoldSeconds: Double {
        get { d.object(forKey: "codexHoldSeconds") as? Double ?? 120 }
        set { d.set(newValue, forKey: "codexHoldSeconds") }
    }
    static var claudeDockDecisions: Bool {
        get { d.object(forKey: "claudeDockDecisions") as? Bool ?? true }
        set { d.set(newValue, forKey: "claudeDockDecisions") }
    }
    /// Solo se cambia desde el menú del Mac. El teléfono no puede activarlo.
    static var allowBypass: Bool {
        get { d.bool(forKey: "allowBypassFromDock") }
        set { d.set(newValue, forKey: "allowBypassFromDock") }
    }
    static var keepAwake: Bool {
        get { d.bool(forKey: "keepAwake") }
        set { d.set(newValue, forKey: "keepAwake") }
    }
    static var autoStart: Bool {
        get { d.object(forKey: "autoStart") as? Bool ?? true }
        set { d.set(newValue, forKey: "autoStart") }
    }
    static var remotePermanent: Bool {
        get { d.bool(forKey: "remotePermanent") }
        set { d.set(newValue, forKey: "remotePermanent") }
    }
    static var codexHoldAlways: Bool {
        get { d.bool(forKey: "codexHoldAlways") }
        set { d.set(newValue, forKey: "codexHoldAlways") }
    }
    static var macWindow: Bool {
        get { d.object(forKey: "macWindow") as? Bool ?? true }
        set { d.set(newValue, forKey: "macWindow") }
    }
    static var usbEnabled: Bool {
        get { d.object(forKey: "usbEnabled") as? Bool ?? true }
        set { d.set(newValue, forKey: "usbEnabled") }
    }
    static var bluetoothEnabled: Bool {
        get { d.bool(forKey: "bluetoothEnabled") }
        set { d.set(newValue, forKey: "bluetoothEnabled") }
    }
    static var macNotices: Bool {
        get { d.bool(forKey: "macNotices") }
        set { d.set(newValue, forKey: "macNotices") }
    }
    static var codexActivity: Bool {         // tarjetas de actividad reciente de ChatGPT y Codex
        get { d.object(forKey: "codexActivity") as? Bool ?? true }
        set { d.set(newValue, forKey: "codexActivity") }
    }
    static var codexTitles: Bool {           // apagado: los títulos de las conversaciones no salen del Mac
        get { d.bool(forKey: "codexTitles") }
        set { d.set(newValue, forKey: "codexTitles") }
    }
    static var updateChecks: Bool {          // buscar versiones nuevas (solo pide update.json; no envía datos)
        get { d.object(forKey: "updateChecks") as? Bool ?? true }
        set { d.set(newValue, forKey: "updateChecks") }
    }
    static var setupDone: Bool {             // el asistente de primer uso ya se completó (o no hacía falta)
        get { d.bool(forKey: "setupDone") }
        set { d.set(newValue, forKey: "setupDone") }
    }
    static var moveDeclined: Bool {          // la persona eligió no mover la app a Aplicaciones
        get { d.bool(forKey: "moveDeclined") }
        set { d.set(newValue, forKey: "moveDeclined") }
    }
    static var phoneLanguage: String {
        get { d.string(forKey: "phoneLanguage") ?? "" }
        set { d.set(newValue, forKey: "phoneLanguage") }
    }
    static var language: String {            // vacío = idioma del Mac
        get { d.string(forKey: "language") ?? "" }
        set { d.set(newValue, forKey: "language") }
    }
    static var mediaEnabled: Bool {
        get { d.bool(forKey: "mediaEnabled") }
        set { d.set(newValue, forKey: "mediaEnabled") }
    }
    static var port: UInt16 {
        let p = d.integer(forKey: "port")
        return p > 1024 && p < 65_535 ? UInt16(p) : Wire.defaultPort
    }
}
