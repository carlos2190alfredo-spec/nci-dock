package com.nciautomation.dock.data

import android.content.Context
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

data class DockSettings(
    val notifApps: Set<String> = emptySet(),
    val showNotifContent: Boolean = false,
    val keepOnWhileCharging: Boolean = true,
    val alwaysOn: Boolean = true,
    val dimAfterMin: Int = 5,
    val deskBrightness: Float = -1f,      // -1 = brillo del sistema
    val weatherEnabled: Boolean = true,
    val city: String = "",               // vacía hasta que la persona elige la suya
    val lat: Double = 0.0,
    val lon: Double = 0.0,
    val timerAlertOn: String = "dock",
    val chime: Boolean = true,
    val mode: String = "test",            // test | desktop | kiosk
    val pinHash: String = "",
    val pageOrder: List<String> = DockPages.ALL,
    val hiddenPages: Set<String> = emptySet(),
    val homeSlots: List<String> = DockPages.DEFAULT_SLOTS,
    val theme: String = "hielo",
    val nightAuto: Boolean = false,
    val ambient: Boolean = true,
    val jumpToDecision: Boolean = true,
    val showEventTitle: Boolean = false,
    val useUsb: Boolean = true,
    val useBluetooth: Boolean = false,
    val btAddress: String = "",
    val popup: Boolean = true,
    val popupOverApps: Boolean = false,
    val vibrate: Boolean = true,
    val pointerSpeed: Float = 1.6f,
    val favorites: Set<String> = emptySet(),
    val limitAlerts: Boolean = true,
    val doneAlertMin: Int = 3,
    val batteryAlert: Boolean = true,
    val language: String = "",            // vacío = idioma del teléfono
    val setupDone: Boolean = false,       // ya se mostraron los «Primeros pasos»
    val updateChecks: Boolean = true,     // buscar versiones nuevas (solo pide el archivo update.json; no envía datos)
) {
    /** Páginas visibles en el orden elegido. «Inicio» siempre está. */
    val visiblePages: List<String> get() = pageOrder.filter { it == "inicio" || it !in hiddenPages }
}

object DockPages {
    val ALL = listOf("inicio", "agentes", "apps", "control", "avisos", "sistema", "reproductor", "mandos", "enfoque")
    /** Orden por defecto de la 0.2: quien no lo cambió recibe el orden nuevo. */
    val OLD_DEFAULT = listOf("inicio", "agentes", "sistema", "reproductor", "mandos", "enfoque")
    /** Huecos de Inicio: arriba‑izquierda, abajo‑izquierda, arriba‑derecha, abajo‑derecha. */
    val DEFAULT_SLOTS = listOf("reloj", "mac", "reproductor", "limites")
    val OLD_SLOTS = listOf("reloj", "mac", "reproductor", "temporizador")
    val WIDGETS = listOf("limites" to trMark("Límites de Claude y Codex"), "reloj" to trMark("Reloj y clima"), "mac" to "MacBook", "reproductor" to trMark("Reproductor"), "temporizador" to trMark("Temporizador"),
        "reunion" to trMark("Próxima reunión"), "avisos" to trMark("Avisos del teléfono"), "hoy" to trMark("Agentes hoy"), "red" to trMark("Red en vivo"))
}

class SettingsStore(ctx: Context) {
    private val p = ctx.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _s = MutableStateFlow(read())
    val state: StateFlow<DockSettings> = _s.asStateFlow()

    private fun read() = DockSettings(
        notifApps = p.getStringSet("notifApps", emptySet())!!.toSet(),
        showNotifContent = p.getBoolean("showNotifContent", false),
        keepOnWhileCharging = p.getBoolean("keepOnWhileCharging", true),
        alwaysOn = p.getBoolean("alwaysOn", true),
        dimAfterMin = p.getInt("dimAfterMin", 5),
        deskBrightness = p.getFloat("deskBrightness", -1f),
        weatherEnabled = p.getBoolean("weatherEnabled", true),
        city = p.getString("city", "")!!,
        lat = p.getFloat("lat", 0f).toDouble(),
        lon = p.getFloat("lon", 0f).toDouble(),
        timerAlertOn = p.getString("timerAlertOn", "dock")!!,
        chime = p.getBoolean("chime", true),
        mode = p.getString("mode", "test")!!,
        pinHash = p.getString("pinHash", "")!!,
        pageOrder = p.getString("pageOrder", null)?.split(",")?.filter { it in DockPages.ALL }
            ?.takeIf { it != DockPages.OLD_DEFAULT }
            ?.let { saved -> saved + DockPages.ALL.filter { it !in saved } } ?: DockPages.ALL,
        hiddenPages = p.getStringSet("hiddenPages", emptySet())!!.toSet(),
        // Quien no cambió los huecos recibe los nuevos valores por defecto (con «Límites»).
        homeSlots = p.getString("homeSlots", null)?.split(",")?.takeIf { it.size == 4 && it != DockPages.OLD_SLOTS } ?: DockPages.DEFAULT_SLOTS,
        theme = p.getString("theme", "hielo")!!,
        nightAuto = p.getBoolean("nightAuto", false),
        ambient = p.getBoolean("ambient", true),
        jumpToDecision = p.getBoolean("jumpToDecision", true),
        showEventTitle = p.getBoolean("showEventTitle", false),
        useUsb = p.getBoolean("useUsb", true),
        useBluetooth = p.getBoolean("useBluetooth", false),
        btAddress = p.getString("btAddress", "")!!,
        popup = p.getBoolean("popup", true),
        popupOverApps = p.getBoolean("popupOverApps", false),
        vibrate = p.getBoolean("vibrate", true),
        pointerSpeed = p.getFloat("pointerSpeed", 1.6f),
        favorites = p.getStringSet("favorites", emptySet())!!.toSet(),
        limitAlerts = p.getBoolean("limitAlerts", true),
        doneAlertMin = p.getInt("doneAlertMin", 3),
        batteryAlert = p.getBoolean("batteryAlert", true),
        language = p.getString("language", "")!!,
        updateChecks = p.getBoolean("updateChecks", true),
        setupDone = p.getBoolean("setupDone", false),
    )

    fun update(f: (DockSettings) -> DockSettings) {
        val n = f(_s.value)
        p.edit()
            .putStringSet("notifApps", n.notifApps).putBoolean("showNotifContent", n.showNotifContent)
            .putBoolean("keepOnWhileCharging", n.keepOnWhileCharging).putInt("dimAfterMin", n.dimAfterMin)
            .putFloat("deskBrightness", n.deskBrightness).putBoolean("weatherEnabled", n.weatherEnabled)
            .putString("city", n.city).putFloat("lat", n.lat.toFloat()).putFloat("lon", n.lon.toFloat())
            .putString("timerAlertOn", n.timerAlertOn).putBoolean("chime", n.chime)
            .putString("mode", n.mode).putString("pinHash", n.pinHash)
            .putString("pageOrder", n.pageOrder.joinToString(",")).putStringSet("hiddenPages", n.hiddenPages)
            .putString("homeSlots", n.homeSlots.joinToString(",")).putString("theme", n.theme)
            .putBoolean("nightAuto", n.nightAuto).putBoolean("ambient", n.ambient)
            .putBoolean("jumpToDecision", n.jumpToDecision).putBoolean("showEventTitle", n.showEventTitle)
            .putBoolean("useUsb", n.useUsb).putBoolean("useBluetooth", n.useBluetooth).putString("btAddress", n.btAddress)
            .putBoolean("alwaysOn", n.alwaysOn).putBoolean("popup", n.popup).putBoolean("popupOverApps", n.popupOverApps).putBoolean("vibrate", n.vibrate)
            .putFloat("pointerSpeed", n.pointerSpeed).putStringSet("favorites", n.favorites)
            .putBoolean("limitAlerts", n.limitAlerts).putInt("doneAlertMin", n.doneAlertMin).putBoolean("batteryAlert", n.batteryAlert).putString("language", n.language).putBoolean("updateChecks", n.updateChecks).putBoolean("setupDone", n.setupDone)
            .apply()
        _s.value = n
    }

    companion object {
        /** PIN de mantenimiento: PBKDF2 con sal fija por instalación (no se guarda el PIN). */
        fun hashPin(pin: String, salt: String): String {
            val f = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA1")
            val k = f.generateSecret(PBEKeySpec(pin.toCharArray(), salt.toByteArray(), 20_000, 256)).encoded
            return k.joinToString("") { "%02x".format(it) }
        }
        fun pinMatches(pin: String, hash: String, salt: String) =
            MessageDigest.isEqual(hashPin(pin, salt).toByteArray(), hash.toByteArray())
    }
}

data class Weather(val city: String, val tempC: Double, val code: Int, val isDay: Boolean, val fetchedAt: Long, val error: String? = null)

/**
 * Clima compacto. Fuente: Open-Meteo (https://open-meteo.com, CC BY 4.0, sin clave, uso no comercial).
 * Se actualiza cada 30 min. Si falla Internet, el resto del dock sigue funcionando.
 */
class WeatherRepository(private val settings: SettingsStore) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _w = MutableStateFlow<Weather?>(null)
    val weather: StateFlow<Weather?> = _w.asStateFlow()
    private var started = false

    fun start() {
        if (started) return; started = true
        scope.launch {
            while (isActive) {
                refresh()
                delay(30 * 60_000L)
            }
        }
    }

    fun refresh() {
        val s = settings.state.value
        if (!s.weatherEnabled) { _w.value = null; return }
        if (s.city.isBlank()) { _w.value = Weather("", Double.NaN, -1, true, 0, tr("Elige tu ciudad en Ajustes › Clima")); return }
        try {
            val url = URL("https://api.open-meteo.com/v1/forecast?latitude=${s.lat}&longitude=${s.lon}&current=temperature_2m,weather_code,is_day&timezone=auto")
            val o = JSONObject(get(url)).getJSONObject("current")
            _w.value = Weather(s.city, o.getDouble("temperature_2m"), o.getInt("weather_code"), o.optInt("is_day", 1) == 1, System.currentTimeMillis())
        } catch (e: Exception) {
            _w.value = _w.value?.copy(error = tr("Sin actualizar")) ?: Weather(s.city, Double.NaN, -1, true, 0, tr("Sin conexión a Internet"))
        }
    }

    /** Geocodificación de la ciudad configurable (Open-Meteo Geocoding). */
    fun setCity(name: String, onDone: (Boolean) -> Unit) {
        scope.launch {
            try {
                val q = URLEncoder.encode(name, "UTF-8")
                val r = JSONObject(get(URL("https://geocoding-api.open-meteo.com/v1/search?name=$q&count=1&language=es&format=json")))
                val first = r.optJSONArray("results")?.optJSONObject(0)
                if (first == null) { onDone(false); return@launch }
                settings.update { it.copy(city = first.getString("name"), lat = first.getDouble("latitude"), lon = first.getDouble("longitude")) }
                refresh(); onDone(true)
            } catch (e: Exception) { onDone(false) }
        }
    }

    private fun get(u: URL): String {
        val c = u.openConnection() as HttpURLConnection
        c.connectTimeout = 6000; c.readTimeout = 6000
        c.setRequestProperty("User-Agent", "NCIDock/0.1")
        return c.inputStream.bufferedReader().use { it.readText() }.also { c.disconnect() }
    }

    companion object {
        fun describe(code: Int): String = when (code) {
            0 -> tr("Despejado"); 1 -> tr("Mayormente despejado"); 2 -> tr("Parcialmente nublado"); 3 -> tr("Nublado")
            45, 48 -> tr("Niebla"); 51, 53, 55 -> tr("Llovizna"); 56, 57 -> tr("Llovizna helada")
            61, 63, 65 -> tr("Lluvia"); 66, 67 -> tr("Lluvia helada"); 71, 73, 75, 77 -> tr("Nieve")
            80, 81, 82 -> tr("Chubascos"); 85, 86 -> tr("Chubascos de nieve"); 95 -> tr("Tormenta"); 96, 99 -> tr("Tormenta con granizo")
            else -> "—"
        }
    }
}
