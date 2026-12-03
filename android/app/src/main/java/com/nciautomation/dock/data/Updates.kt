package com.nciautomation.dock.data

import android.content.ContentValues
import android.content.Context
import android.os.Build
import android.provider.MediaStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** Una versión nueva anunciada por `update.json` (el archivo que se adjunta a cada versión publicada). */
data class UpdateInfo(val version: String, val notes: String, val url: String, val sha256: String, val versionCode: Int?)

/** Lógica pura y sin red: se prueba con JUnit. */
object Updates {
    /** Devuelve la actualización para [variant] si existe; nil si el archivo no tiene la forma esperada. */
    fun parse(json: String, manifestUrl: String, variant: String, lang: String, allowInsecure: Boolean = false): UpdateInfo? = try {
        val root = Json.parseToJsonElement(json).jsonObject
        if ((root["schema"]?.jsonPrimitive?.intOrNull ?: 1) != 1) null else {
            val version = root["version"]?.jsonPrimitive?.contentOrNull?.takeIf { Regex("^\\d+(\\.\\d+){1,3}$").matches(it) }
            val asset = root["android"]?.jsonObject?.get(variant)?.jsonObject
            val url = asset?.get("url")?.jsonPrimitive?.contentOrNull
            val sha = asset?.get("sha256")?.jsonPrimitive?.contentOrNull?.lowercase()
            if (version == null || url == null || sha == null || !Regex("^[0-9a-f]{64}$").matches(sha) || !allowedDownload(manifestUrl, url, allowInsecure)) null
            else UpdateInfo(version, notes(root["notes"] as? JsonObject, lang), url, sha, asset["versionCode"]?.jsonPrimitive?.intOrNull)
        }
    } catch (_: Exception) { null }

    private fun notes(o: JsonObject?, lang: String): String =
        (o?.get(lang) ?: o?.get("en") ?: o?.get("es"))?.jsonPrimitive?.contentOrNull.orEmpty().take(600)

    /** «0.8.0» es más nuevo que «0.7.10-sideload». Compara número a número; lo que sigue a «-» se ignora. */
    fun isNewer(candidate: String, current: String): Boolean {
        fun parts(v: String) = v.substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
        val a = parts(candidate); val b = parts(current)
        for (i in 0 until maxOf(a.size, b.size)) {
            val x = a.getOrElse(i) { 0 }; val y = b.getOrElse(i) { 0 }
            if (x != y) return x > y
        }
        return false
    }

    /**
     * El archivo solo puede apuntar a descargas de la misma publicación: si la dirección del manifiesto contiene
     * «/releases/», la descarga debe empezar igual; si no, debe estar en la misma carpeta. Solo HTTPS
     * (HTTP únicamente en compilaciones de desarrollo, para pruebas locales).
     */
    fun allowedDownload(manifestUrl: String, url: String, allowInsecure: Boolean): Boolean {
        if (!url.startsWith("https://") && !(allowInsecure && url.startsWith("http://"))) return false
        val base = manifestUrl.substringBefore("/releases/", "").let { if (it.isEmpty()) manifestUrl.substringBeforeLast('/') + "/" else "$it/releases/" }
        return url.startsWith(base) && !url.contains("..")
    }

    fun hex(bytes: ByteArray) = bytes.joinToString("") { "%02x".format(it) }
}

sealed class UpdateState {
    data object Idle : UpdateState()
    data object Checking : UpdateState()
    data class UpToDate(val at: Long) : UpdateState()
    data class Available(val info: UpdateInfo) : UpdateState()
    data class Downloading(val info: UpdateInfo, val percent: Int) : UpdateState()
    data class Ready(val info: UpdateInfo, val fileName: String, val uri: String = "") : UpdateState()
    data class Failed(val message: String) : UpdateState()
    val newer: UpdateInfo? get() = when (this) { is Available -> info; is Downloading -> info; is Ready -> info; else -> null }
}

/** Busca versiones nuevas y descarga el APK verificado. Nunca instala: la persona confirma en el sistema. */
class UpdateRepository(private val ctx: Context, private val manifestUrl: String, private val variant: String,
                       private val currentVersion: String, private val currentCode: Int, private val allowInsecure: Boolean,
                       private val language: () -> String, private val failText: (String) -> String) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow<UpdateState>(UpdateState.Idle)
    val state: StateFlow<UpdateState> = _state.asStateFlow()
    val configured get() = manifestUrl.isNotBlank()

    fun check() {
        if (!configured || _state.value is UpdateState.Checking || _state.value is UpdateState.Downloading) return
        val before = _state.value
        _state.value = UpdateState.Checking
        scope.launch {
            _state.value = try {
                val text = get(manifestUrl, 64 * 1024).toString(Charsets.UTF_8)
                val info = Updates.parse(text, manifestUrl, variant, language(), allowInsecure)
                when {
                    info == null -> if (before is UpdateState.Ready || before is UpdateState.Available) before else UpdateState.UpToDate(System.currentTimeMillis())
                    Updates.isNewer(info.version, currentVersion) || (info.versionCode != null && info.versionCode > currentCode && info.version == currentVersion.substringBefore('-')) ->
                        if (before is UpdateState.Ready && before.info == info) before else UpdateState.Available(info)
                    else -> UpdateState.UpToDate(System.currentTimeMillis())
                }
            } catch (e: Exception) { UpdateState.Failed(failText(e.javaClass.simpleName)) }
        }
    }

    /** Descarga, comprueba la huella SHA-256 y deja el archivo en Descargas. */
    fun download() {
        val info = _state.value.newer ?: return
        if (_state.value is UpdateState.Downloading) return
        _state.value = UpdateState.Downloading(info, 0)
        scope.launch {
            val tmp = File(ctx.cacheDir, "update.apk.part")
            _state.value = try {
                val bytes = get(info.url, 60L * 1024 * 1024) { p -> _state.value = UpdateState.Downloading(info, p) }
                val sum = Updates.hex(MessageDigest.getInstance("SHA-256").digest(bytes))
                if (sum != info.sha256) throw SecurityException("hash")
                val name = "NCI-Dock-${info.version}-sideload-release.apk"
                if (Build.VERSION.SDK_INT >= 29) {
                    val values = ContentValues().apply {
                        put(MediaStore.Downloads.DISPLAY_NAME, name); put(MediaStore.Downloads.MIME_TYPE, "application/vnd.android.package-archive")
                        put(MediaStore.Downloads.RELATIVE_PATH, "Download")
                    }
                    val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: throw java.io.IOException("store")
                    ctx.contentResolver.openOutputStream(uri)!!.use { it.write(bytes) }
                    UpdateState.Ready(info, name, uri.toString())
                } else throw java.io.IOException("api")
            } catch (e: Exception) {
                UpdateState.Failed(failText(if (e is SecurityException) "hash" else e.javaClass.simpleName))
            } finally { tmp.delete() }
        }
    }

    /**
     * Abre el instalador de Android con el APK ya verificado. La persona confirma allí; la app no instala nada sola.
     * Devuelve false si falta el permiso de «instalar apps desconocidas» (se abre su pantalla para concederlo).
     */
    fun install(): Boolean {
        val ready = _state.value as? UpdateState.Ready ?: return false
        if (ready.uri.isBlank()) return false
        val nm = ctx.packageManager
        if (Build.VERSION.SDK_INT >= 26 && !nm.canRequestPackageInstalls()) {
            try { ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                android.net.Uri.parse("package:${ctx.packageName}")).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
            return false
        }
        return try {
            ctx.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW)
                .setDataAndType(android.net.Uri.parse(ready.uri), "application/vnd.android.package-archive")
                .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION or android.content.Intent.FLAG_ACTIVITY_NEW_TASK))
            true
        } catch (_: Exception) { false }
    }

    private fun get(address: String, max: Long, progress: ((Int) -> Unit)? = null): ByteArray {
        val c = URL(address).openConnection() as HttpURLConnection
        c.connectTimeout = 8000; c.readTimeout = 15000; c.instanceFollowRedirects = true
        c.setRequestProperty("User-Agent", "NCIDock/$currentVersion")
        try {
            if (c.responseCode != 200) throw java.io.IOException("http ${c.responseCode}")
            if (!c.url.protocol.equals("https", true) && !allowInsecure) throw SecurityException("redirect")
            val total = c.contentLengthLong
            if (total > max) throw java.io.IOException("size")
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(32 * 1024); var done = 0L; var last = -1
            c.inputStream.use { s -> while (true) {
                val n = s.read(buf); if (n < 0) break
                done += n; if (done > max) throw java.io.IOException("size")
                out.write(buf, 0, n)
                if (progress != null && total > 0) { val p = (done * 100 / total).toInt(); if (p != last) { last = p; progress(p) } }
            } }
            return out.toByteArray()
        } finally { c.disconnect() }
    }
}
