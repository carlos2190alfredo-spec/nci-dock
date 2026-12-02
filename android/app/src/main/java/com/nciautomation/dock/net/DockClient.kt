package com.nciautomation.dock.net

import com.nciautomation.dock.data.tr
import android.os.SystemClock
import android.util.Base64
import org.json.JSONObject
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.security.interfaces.ECPublicKey

class PairException(val code: String, message: String) : Exception(message)

/** Transporte enmarcado: 4 bytes de longitud (big endian) + cuerpo. Sirve para TCP (Wi‑Fi o cable) y Bluetooth. */
class FramedSocket private constructor(input0: InputStream, output0: OutputStream, private val closer: () -> Unit) : AutoCloseable {
    private val input = DataInputStream(input0.buffered())
    private val output = DataOutputStream(output0.buffered())

    /** Momento de la última trama recibida: un vigilante cierra la conexión muerta (Bluetooth no admite plazos de lectura). */
    @Volatile var lastRx: Long = SystemClock.elapsedRealtime()
        private set

    fun read(): ByteArray {
        val len = input.readInt()
        if (len <= 0 || len > 512 * 1024) throw IOException(tr("trama inválida"))
        return ByteArray(len).also { input.readFully(it); lastRx = SystemClock.elapsedRealtime() }
    }

    @Synchronized fun write(b: ByteArray) {
        output.writeInt(b.size); output.write(b); output.flush()
    }

    fun readJson(): JSONObject = JSONObject(String(read(), Charsets.UTF_8))
    fun writeJson(o: JSONObject) = write(o.toString().toByteArray(Charsets.UTF_8))

    override fun close() { try { closer() } catch (_: Exception) {} }

    companion object {
        fun tcp(host: String, port: Int, connectTimeoutMs: Int = 3000): FramedSocket {
            val s = Socket()
            try {
                s.tcpNoDelay = true; s.keepAlive = true
                s.connect(InetSocketAddress(host, port), connectTimeoutMs)
                s.soTimeout = 12_000
                return FramedSocket(s.getInputStream(), s.getOutputStream()) { s.close() }
            } catch (e: Exception) { s.close(); throw e }
        }

        fun stream(input: InputStream, output: OutputStream, closer: () -> Unit) = FramedSocket(input, output, closer)
    }
}

data class PairResult(val deviceId: String, val deviceKey: ByteArray, val macName: String, val fingerprint: String)

object DockHandshake {
    private fun b64(b: ByteArray) = Base64.encodeToString(b, Base64.NO_WRAP)
    private fun unb64(s: String) = Base64.decode(s, Base64.NO_WRAP)

    /**
     * Emparejamiento. [expectedFingerprint] procede del QR (si se escaneó) y se exige que coincida
     * con la clave del Mac antes de confiar en él. Con código manual, la autenticación mutua la da
     * el conocimiento del token de un solo uso.
     */
    fun pair(host: String, port: Int, token: ByteArray, expectedFingerprint: String?, name: String, model: String): PairResult {
        FramedSocket.tcp(host, port, 4000).use { s ->
            val kp = DockCrypto.newKeyPair()
            val devPub = DockCrypto.x963(kp.public as ECPublicKey)
            val nc = DockCrypto.random(16)
            s.writeJson(JSONObject().put("type", "pair").put("lang", com.nciautomation.dock.data.I18n.code).put("devicePub", b64(devPub)).put("nc", b64(nc)).put("name", name).put("model", model))
            val ch = s.readJson()
            if (ch.optString("type") == "error") throw PairException(ch.optString("code"), ch.optString("message"))
            val macPub = unb64(ch.getString("macPub"))
            val ns = unb64(ch.getString("ns"))
            val fp = DockCrypto.fingerprint(macPub)
            if (expectedFingerprint != null && !expectedFingerprint.equals(fp, ignoreCase = true)) {
                throw PairException("fingerprint", tr("La huella del Mac no coincide con el QR. Conexión cancelada."))
            }
            val k = DockCrypto.pairingKey(DockCrypto.ecdh(kp, macPub), token, nc, ns)
            val cm = DockCrypto.hmac(k, "client".toByteArray(), devPub, macPub)
            s.writeJson(JSONObject().put("type", "pair_confirm").put("cm", b64(cm)))
            val ok = s.readJson()
            if (ok.optString("type") == "error") throw PairException(ok.optString("code"), ok.optString("message"))
            val sm = unb64(ok.getString("sm"))
            if (!DockCrypto.constantTimeEquals(sm, DockCrypto.hmac(k, "server".toByteArray(), devPub, macPub))) {
                throw PairException("server_proof", tr("El Mac no demostró conocer el código. Conexión cancelada."))
            }
            return PairResult(ok.getString("deviceId"), DockCrypto.deviceKey(k), ch.optString("macName", "Mac"), fp)
        }
    }

    class Session(val socket: FramedSocket, private val sealer: FrameSealer, private val opener: FrameOpener) : AutoCloseable {
        fun send(cmd: ClientCommand) = socket.write(sealer.seal(DockJson.encodeToString(ClientCommand.serializer(), cmd).toByteArray()))
        fun receive(): ServerMessage {
            val f = socket.read()
            val pt = opener.open(f) ?: throw IOException(tr("trama rechazada"))
            return DockJson.decodeFromString(ServerMessage.serializer(), String(pt, Charsets.UTF_8))
        }
        override fun close() = socket.close()
    }

    fun open(s: FramedSocket, deviceId: String, dk: ByteArray): Session {
        try {
            val nc = DockCrypto.random(16)
            s.writeJson(JSONObject().put("type", "hello").put("lang", com.nciautomation.dock.data.I18n.code).put("deviceId", deviceId).put("nc", b64(nc)))
            val ch = s.readJson()
            if (ch.optString("type") == "error") throw PairException(ch.optString("code"), ch.optString("message"))
            val ns = unb64(ch.getString("ns"))
            val (c2s, s2c) = DockCrypto.sessionKeys(dk, nc, ns)
            return Session(s, FrameSealer(c2s), FrameOpener(s2c))
        } catch (e: Exception) { s.close(); throw e }
    }
}
