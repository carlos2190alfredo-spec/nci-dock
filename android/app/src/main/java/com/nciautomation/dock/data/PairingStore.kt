package com.nciautomation.dock.data

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class Pairing(val deviceId: String, val deviceKey: ByteArray, val host: String, val port: Int, val macName: String, val macFingerprint: String)

/**
 * Credencial por dispositivo (DK) cifrada con una clave AES de Android Keystore que nunca sale
 * del almacén del sistema. En SharedPreferences solo queda el texto cifrado.
 */
class PairingStore(ctx: Context) {
    private val prefs = ctx.getSharedPreferences("pairing", Context.MODE_PRIVATE)
    private val alias = "ncidock_master_v1"

    private fun masterKey(): SecretKey {
        val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (ks.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let { return it.secretKey }
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        gen.init(
            KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return gen.generateKey()
    }

    fun save(p: Pairing) {
        val c = Cipher.getInstance("AES/GCM/NoPadding")
        c.init(Cipher.ENCRYPT_MODE, masterKey())
        val ct = c.doFinal(p.deviceKey)
        prefs.edit()
            .putString("deviceId", p.deviceId)
            .putString("dk", Base64.encodeToString(c.iv + ct, Base64.NO_WRAP))
            .putString("host", p.host).putInt("port", p.port)
            .putString("macName", p.macName).putString("fp", p.macFingerprint)
            .apply()
    }

    fun load(): Pairing? {
        val id = prefs.getString("deviceId", null) ?: return null
        val blob = Base64.decode(prefs.getString("dk", null) ?: return null, Base64.NO_WRAP)
        return try {
            val c = Cipher.getInstance("AES/GCM/NoPadding")
            c.init(Cipher.DECRYPT_MODE, masterKey(), GCMParameterSpec(128, blob.copyOfRange(0, 12)))
            val dk = c.doFinal(blob, 12, blob.size - 12)
            Pairing(id, dk, prefs.getString("host", "") ?: "", prefs.getInt("port", 47420),
                prefs.getString("macName", "Mac") ?: "Mac", prefs.getString("fp", "") ?: "")
        } catch (e: Exception) { null }
    }

    fun updateHost(host: String, port: Int) { prefs.edit().putString("host", host).putInt("port", port).apply() }

    fun clear() { prefs.edit().clear().apply() }
}
