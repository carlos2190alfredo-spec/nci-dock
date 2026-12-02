package com.nciautomation.dock.net

import com.nciautomation.dock.data.tr
import java.math.BigInteger
import java.security.AlgorithmParameters
import java.security.KeyFactory
import java.security.KeyPair
import java.security.KeyPairGenerator
import java.security.MessageDigest
import java.security.SecureRandom
import java.security.interfaces.ECPublicKey
import java.security.spec.ECGenParameterSpec
import java.security.spec.ECParameterSpec
import java.security.spec.ECPoint
import java.security.spec.ECPublicKeySpec
import javax.crypto.Cipher
import javax.crypto.KeyAgreement
import javax.crypto.Mac
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.SecretKeySpec

/**
 * Protocolo criptográfico de NCI Dock v1. Debe coincidir con mac/Sources/DockCore/Crypto.swift.
 * ECDH P-256 + HKDF-SHA256 + HMAC-SHA256 + AES-256-GCM con contador como nonce.
 */
object DockCrypto {
    private val rng = SecureRandom()

    fun random(n: Int): ByteArray = ByteArray(n).also { rng.nextBytes(it) }

    fun hmac(key: ByteArray, vararg parts: ByteArray): ByteArray {
        val m = Mac.getInstance("HmacSHA256")
        m.init(SecretKeySpec(key, "HmacSHA256"))
        parts.forEach { m.update(it) }
        return m.doFinal()
    }

    /** RFC 5869. Una sal vacía equivale a 32 ceros. */
    fun hkdf(ikm: ByteArray, salt: ByteArray, info: ByteArray, length: Int = 32): ByteArray {
        val prk = hmac(if (salt.isEmpty()) ByteArray(32) else salt, ikm)
        val out = java.io.ByteArrayOutputStream()
        var t = ByteArray(0)
        var i = 1
        while (out.size() < length) {
            t = hmac(prk, t, info, byteArrayOf(i.toByte()))
            out.write(t)
            i++
        }
        return out.toByteArray().copyOf(length)
    }

    fun sha256(d: ByteArray): ByteArray = MessageDigest.getInstance("SHA-256").digest(d)

    fun fingerprint(pub: ByteArray): String = sha256(pub).copyOf(8).joinToString("") { "%02x".format(it) }

    fun newKeyPair(): KeyPair = KeyPairGenerator.getInstance("EC").apply { initialize(ECGenParameterSpec("secp256r1")) }.generateKeyPair()

    /** Clave pública en formato X9.63 sin comprimir (65 bytes), igual que CryptoKit. */
    fun x963(pub: ECPublicKey): ByteArray {
        val x = unsigned32(pub.w.affineX); val y = unsigned32(pub.w.affineY)
        return byteArrayOf(0x04) + x + y
    }

    private fun unsigned32(b: BigInteger): ByteArray {
        val raw = b.toByteArray()
        return when {
            raw.size == 32 -> raw
            raw.size > 32 -> raw.copyOfRange(raw.size - 32, raw.size)
            else -> ByteArray(32 - raw.size) + raw
        }
    }

    private val p256Params: ECParameterSpec by lazy {
        AlgorithmParameters.getInstance("EC").apply { init(ECGenParameterSpec("secp256r1")) }
            .getParameterSpec(ECParameterSpec::class.java)
    }

    fun publicFromX963(b: ByteArray): ECPublicKey {
        require(b.size == 65 && b[0] == 0x04.toByte()) { tr("clave pública inválida") }
        val pt = ECPoint(BigInteger(1, b.copyOfRange(1, 33)), BigInteger(1, b.copyOfRange(33, 65)))
        return KeyFactory.getInstance("EC").generatePublic(ECPublicKeySpec(pt, p256Params)) as ECPublicKey
    }

    fun ecdh(kp: KeyPair, peerX963: ByteArray): ByteArray {
        val ka = KeyAgreement.getInstance("ECDH")
        ka.init(kp.private)
        ka.doPhase(publicFromX963(peerX963), true)
        return ka.generateSecret()
    }

    fun pairingKey(shared: ByteArray, token: ByteArray, nc: ByteArray, ns: ByteArray) =
        hkdf(shared, token, "ncidock-pair-v1".toByteArray() + nc + ns)

    fun deviceKey(k: ByteArray) = hkdf(k, ByteArray(0), "ncidock-device-key-v1".toByteArray())

    fun sessionKeys(dk: ByteArray, nc: ByteArray, ns: ByteArray): Pair<ByteArray, ByteArray> {
        val salt = nc + ns
        return hkdf(dk, salt, "ncidock-c2s-v1".toByteArray()) to hkdf(dk, salt, "ncidock-s2c-v1".toByteArray())
    }

    fun constantTimeEquals(a: ByteArray, b: ByteArray) = MessageDigest.isEqual(a, b)
}

class FrameSealer(key: ByteArray) {
    private val k = SecretKeySpec(key, "AES")
    private var counter = 0L
    @Synchronized fun seal(plain: ByteArray): ByteArray {
        counter++
        val ctr = java.nio.ByteBuffer.allocate(8).putLong(counter).array()
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, k, GCMParameterSpec(128, ByteArray(4) + ctr))
        return ctr + c.doFinal(plain)
    }
}

class FrameOpener(key: ByteArray) {
    private val k = SecretKeySpec(key, "AES")
    private var last = 0L
    /** Devuelve null si la trama es repetida, está manipulada o es corta. */
    @Synchronized fun open(frame: ByteArray): ByteArray? {
        if (frame.size < 24) return null
        val ctr = java.nio.ByteBuffer.wrap(frame, 0, 8).long
        if (ctr <= last) return null
        return try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, k, GCMParameterSpec(128, ByteArray(4) + frame.copyOfRange(0, 8)))
            c.doFinal(frame, 8, frame.size - 8).also { last = ctr }
        } catch (e: Exception) { null }
    }
}

object Base32 {
    private const val ALPHA = "ABCDEFGHIJKLMNOPQRSTUVWXYZ234567"
    fun decode(s: String): ByteArray? {
        val clean = s.uppercase().filter { !it.isWhitespace() && it != '-' }.map { if (it == '0') 'O' else if (it == '1') 'I' else it }
        val out = java.io.ByteArrayOutputStream()
        var buf = 0; var bits = 0
        for (ch in clean) {
            val v = ALPHA.indexOf(ch); if (v < 0) return null
            buf = (buf shl 5) or v; bits += 5
            if (bits >= 8) { out.write((buf shr (bits - 8)) and 0xff); bits -= 8 }
        }
        return out.toByteArray()
    }
}
