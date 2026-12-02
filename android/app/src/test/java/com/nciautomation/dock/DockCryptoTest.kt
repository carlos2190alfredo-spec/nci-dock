package com.nciautomation.dock

import com.nciautomation.dock.net.Base32
import com.nciautomation.dock.net.DockCrypto
import com.nciautomation.dock.net.FrameOpener
import com.nciautomation.dock.net.FrameSealer
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.security.interfaces.ECPublicKey

class DockCryptoTest {
    private fun hex(b: ByteArray) = b.joinToString("") { "%02x".format(it) }

    @Test fun hkdfRfc5869Case1() {
        val okm = DockCrypto.hkdf(ByteArray(22) { 0x0b }, ByteArray(13) { it.toByte() }, ByteArray(10) { (0xf0 + it).toByte() }, 42)
        assertEquals("3cb25f25faacd57a90434f64d0362f2a2d2d0a90cf1a5a4c5db02d56ecc4c5bf34007208d5b887185865", hex(okm))
    }

    /** Vectores producidos por mac/.build/release/dockcore-selftest (Swift/CryptoKit): compatibilidad entre plataformas. */
    @Test fun sessionKeysMatchSwift() {
        val (c2s, _) = DockCrypto.sessionKeys(ByteArray(32) { 7 }, ByteArray(16) { 1 }, ByteArray(16) { 2 })
        assertEquals("92e17d097803acef9d74bfebd73647f77395badd495279db4802aa971569bfcf", hex(c2s))
        val frame = java.util.Base64.getDecoder().decode("AAAAAAAAAAEZHykE9vP2R7AibbVdwWR7VRCLuw==")
        assertEquals("ping", String(FrameOpener(c2s).open(frame)!!))
        assertArrayEquals(frame, FrameSealer(c2s).seal("ping".toByteArray()))
    }

    @Test fun replayAndTamperRejected() {
        val k = DockCrypto.random(32)
        val s = FrameSealer(k); val o = FrameOpener(k)
        val f1 = s.seal("a".toByteArray()); val f2 = s.seal("b".toByteArray())
        assertEquals("a", String(o.open(f1)!!))
        assertNull(o.open(f1))
        val bad = f2.copyOf(); bad[bad.size - 1] = (bad.last().toInt() xor 1).toByte()
        assertNull(o.open(bad))
        assertEquals("b", String(o.open(f2)!!))
    }

    @Test fun ecdhAndX963Roundtrip() {
        val a = DockCrypto.newKeyPair(); val b = DockCrypto.newKeyPair()
        val pa = DockCrypto.x963(a.public as ECPublicKey); val pb = DockCrypto.x963(b.public as ECPublicKey)
        assertEquals(65, pa.size)
        assertArrayEquals(DockCrypto.ecdh(a, pb), DockCrypto.ecdh(b, pa))
    }

    @Test fun base32Manual() {
        val tok = byteArrayOf(0x01, 0x23, 0x45, 0x67, 0x89.toByte(), 0xab.toByte(), 0xcd.toByte(), 0xef.toByte(), 0x10, 0x32)
        // Mismo código que genera el Mac: AERUKZ4JVPG66EBS, escrito con guiones y minúsculas.
        assertArrayEquals(tok, Base32.decode("aeru-kz4j-vpg6-6ebs"))
    }
}
