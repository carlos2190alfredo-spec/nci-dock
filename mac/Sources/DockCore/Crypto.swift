import Foundation
import CryptoKit

/// Protocolo criptográfico de NCI Dock (v1). Debe coincidir byte a byte con
/// android/app/src/main/java/com/nciautomation/dock/net/DockCrypto.kt
///
/// Emparejamiento:
///   T   = token de un solo uso (10 bytes) mostrado en QR o como código de 16 caracteres base32.
///   K   = HKDF-SHA256(ikm: ECDH-P256(device, mac), salt: T, info: "ncidock-pair-v1" || nc || ns, 32)
///   cm  = HMAC-SHA256(K, "client" || devicePub || macPub)   (el teléfono demuestra conocer T)
///   sm  = HMAC-SHA256(K, "server" || devicePub || macPub)   (el Mac demuestra conocer T)
///   DK  = HKDF-SHA256(ikm: K, salt: empty, info: "ncidock-device-key-v1", 32)
/// Sesión:
///   c2s = HKDF(DK, salt: nc || ns, info: "ncidock-c2s-v1"), s2c = HKDF(DK, salt: nc || ns, info: "ncidock-s2c-v1")
///   Cada trama cifrada = contador (8 bytes BE) || AES-256-GCM(ciphertext || tag), nonce = 0x00000000 || contador.
public enum DockCrypto {
    public static func randomBytes(_ n: Int) -> Data {
        var d = Data(count: n)
        _ = d.withUnsafeMutableBytes { SecRandomCopyBytes(kSecRandomDefault, n, $0.baseAddress!) }
        return d
    }

    public static func hkdf(ikm: Data, salt: Data, info: Data, length: Int = 32) -> Data {
        let key = HKDF<SHA256>.deriveKey(inputKeyMaterial: SymmetricKey(data: ikm), salt: salt, info: info, outputByteCount: length)
        return key.withUnsafeBytes { Data($0) }
    }

    public static func hmac(key: Data, _ parts: Data...) -> Data {
        var h = HMAC<SHA256>(key: SymmetricKey(data: key))
        for p in parts { h.update(data: p) }
        return Data(h.finalize())
    }

    public static func sha256(_ d: Data) -> Data { Data(SHA256.hash(data: d)) }

    /// Huella corta de la clave pública del Mac (primeros 8 bytes del SHA-256, en hex).
    public static func fingerprint(_ pub: Data) -> String {
        sha256(pub).prefix(8).map { String(format: "%02x", $0) }.joined()
    }

    public static func ecdh(privateKey: P256.KeyAgreement.PrivateKey, peerX963: Data) throws -> Data {
        let peer = try P256.KeyAgreement.PublicKey(x963Representation: peerX963)
        let secret = try privateKey.sharedSecretFromKeyAgreement(with: peer)
        return secret.withUnsafeBytes { Data($0) }
    }

    public static func pairingKey(shared: Data, token: Data, nc: Data, ns: Data) -> Data {
        hkdf(ikm: shared, salt: token, info: Data("ncidock-pair-v1".utf8) + nc + ns)
    }

    public static func deviceKey(pairingKey k: Data) -> Data {
        hkdf(ikm: k, salt: Data(), info: Data("ncidock-device-key-v1".utf8))
    }

    public static func sessionKeys(deviceKey: Data, nc: Data, ns: Data) -> (c2s: Data, s2c: Data) {
        let salt = nc + ns
        return (hkdf(ikm: deviceKey, salt: salt, info: Data("ncidock-c2s-v1".utf8)),
                hkdf(ikm: deviceKey, salt: salt, info: Data("ncidock-s2c-v1".utf8)))
    }

    public static func constantTimeEqual(_ a: Data, _ b: Data) -> Bool {
        guard a.count == b.count else { return false }
        var r: UInt8 = 0
        for i in 0..<a.count { r |= a[a.startIndex + i] ^ b[b.startIndex + i] }
        return r == 0
    }
}

public enum FrameError: Error { case replay, tooShort, decrypt }

/// Cifrado de tramas en un sentido, con contador monotónico (anti‑repetición).
public final class FrameSealer {
    private let key: SymmetricKey
    private var counter: UInt64 = 0
    public init(key: Data) { self.key = SymmetricKey(data: key) }

    public func seal(_ plaintext: Data) throws -> Data {
        counter += 1
        var ctr = counter.bigEndian
        let ctrData = Data(bytes: &ctr, count: 8)
        let nonce = try AES.GCM.Nonce(data: Data(count: 4) + ctrData)
        let box = try AES.GCM.seal(plaintext, using: key, nonce: nonce)
        return ctrData + box.ciphertext + box.tag
    }
}

public final class FrameOpener {
    private let key: SymmetricKey
    private var last: UInt64 = 0
    public init(key: Data) { self.key = SymmetricKey(data: key) }

    public func open(_ frame: Data) throws -> Data {
        guard frame.count >= 8 + 16 else { throw FrameError.tooShort }
        let b = [UInt8](frame)
        var ctr: UInt64 = 0
        for i in 0..<8 { ctr = (ctr << 8) | UInt64(b[i]) }
        guard ctr > last else { throw FrameError.replay }
        let nonce = try AES.GCM.Nonce(data: Data(count: 4) + Data(b[0..<8]))
        let ct = Data(b[8..<(b.count - 16)])
        let tag = Data(b[(b.count - 16)...])
        do {
            let box = try AES.GCM.SealedBox(nonce: nonce, ciphertext: ct, tag: tag)
            let pt = try AES.GCM.open(box, using: key)
            last = ctr
            return pt
        } catch { throw FrameError.decrypt }
    }
}

/// Base32 RFC 4648 sin relleno (alfabeto A‑Z2‑7). El código manual se muestra en grupos de 4.
public enum Base32 {
    static let alphabet = Array("ABCDEFGHIJKLMNOPQRSTUVWXYZ234567")

    public static func encode(_ data: Data) -> String {
        var out = ""; var buffer = 0; var bits = 0
        for byte in data {
            buffer = (buffer << 8) | Int(byte); bits += 8
            while bits >= 5 { out.append(alphabet[(buffer >> (bits - 5)) & 31]); bits -= 5 }
        }
        if bits > 0 { out.append(alphabet[(buffer << (5 - bits)) & 31]) }
        return out
    }

    public static func decode(_ s: String) -> Data? {
        let clean = s.uppercased().filter { !$0.isWhitespace && $0 != "-" }
            .map { $0 == "0" ? Character("O") : ($0 == "1" ? Character("I") : $0) }
        var out = Data(); var buffer = 0; var bits = 0
        for c in clean {
            guard let v = alphabet.firstIndex(of: c) else { return nil }
            buffer = (buffer << 5) | v; bits += 5
            if bits >= 8 { out.append(UInt8((buffer >> (bits - 8)) & 0xff)); bits -= 8 }
        }
        return out
    }

    public static func grouped(_ s: String) -> String {
        stride(from: 0, to: s.count, by: 4).map { i -> String in
            let a = s.index(s.startIndex, offsetBy: i)
            let b = s.index(a, offsetBy: min(4, s.count - i))
            return String(s[a..<b])
        }.joined(separator: "-")
    }
}
