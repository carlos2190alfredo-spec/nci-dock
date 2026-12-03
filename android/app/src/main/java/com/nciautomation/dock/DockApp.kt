package com.nciautomation.dock

import com.nciautomation.dock.data.tr
import com.nciautomation.dock.data.I18n
import android.app.AlarmManager
import android.app.Application
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ProcessLifecycleOwner
import com.nciautomation.dock.data.Alerts
import com.nciautomation.dock.data.LimitAlert
import com.nciautomation.dock.data.DockRepository
import com.nciautomation.dock.data.Link
import com.nciautomation.dock.data.SettingsStore
import com.nciautomation.dock.data.WeatherRepository
import com.nciautomation.dock.net.DockTimer
import com.nciautomation.dock.net.DockSnapshot
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

class DockApp : Application() {
    lateinit var repo: DockRepository
    lateinit var settings: SettingsStore
    lateinit var weather: WeatherRepository
    lateinit var updates: com.nciautomation.dock.data.UpdateRepository
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val seenRequests = mutableSetOf<String>()
    /** Temporizadores ya avisados en este teléfono (evita doble aviso entre alarma local y pantalla). */
    val alertedTimers = java.util.Collections.synchronizedSet(mutableSetOf<String>())

    /** Aviso sonoro corto y finito (sin bucles) para un temporizador vencido. */
    fun timerTone(id: String) {
        if (!alertedTimers.add(id)) return
        try {
            val tg = android.media.ToneGenerator(android.media.AudioManager.STREAM_ALARM, 90)
            tg.startTone(android.media.ToneGenerator.TONE_CDMA_ALERT_CALL_GUARD, 1500)
            android.os.Handler(mainLooper).postDelayed({ tg.release() }, 2000)
        } catch (_: Exception) {}
    }

    override fun onCreate() {
        super.onCreate()
        settings = SettingsStore(this)
        I18n.init(assets, settings.state.value.language)
        repo = DockRepository(this, settings)
        weather = WeatherRepository(settings)
        updates = com.nciautomation.dock.data.UpdateRepository(this, BuildConfig.UPDATE_URL, BuildConfig.FLAVOR, BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE,
            allowInsecure = BuildConfig.DEBUG, language = { I18n.code }, failText = { tr("No se pudo comprobar o descargar la actualización ({0})", it) })
        createChannels()
        repo.start()
        com.nciautomation.dock.widget.DockWidgets.watch(this, repo, scope)
        weather.start()
        watchAlerts()
        watchUpdates()
    }

    /** Busca versiones nuevas poco después de abrir y cada 12 horas. Solo descarga el archivo update.json. */
    private fun watchUpdates() {
        if (!updates.configured) return
        scope.launch {
            kotlinx.coroutines.delay(3_000)
            while (true) {
                checkUpdatesNow()
                kotlinx.coroutines.delay(12 * 3600_000L)
            }
        }
    }

    private var lastUpdateCheck = 0L
    /** Al abrir el dock se busca de inmediato (como mucho cada 5 min, para no repetir al volver de otra app). */
    fun checkUpdatesNow(force: Boolean = false) {
        if (!updates.configured || !settings.state.value.updateChecks) return
        val now = System.currentTimeMillis()
        if (!force && now - lastUpdateCheck < 5 * 60_000L) return
        lastUpdateCheck = now
        updates.check()
    }

    fun createChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(NotificationChannel(CH_LINK, tr("Conexión con el Mac"), NotificationManager.IMPORTANCE_MIN))
        nm.createNotificationChannel(NotificationChannel(CH_AGENT, tr("Solicitudes de agentes"), NotificationManager.IMPORTANCE_HIGH))
        nm.createNotificationChannel(NotificationChannel(CH_TIMER, tr("Temporizadores"), NotificationManager.IMPORTANCE_HIGH))
    }

    /**
     * Avisos del sistema solo cuando el dock no está en primer plano: solicitudes nuevas de agentes
     * (deduplicadas por id) y temporizadores. Las alarmas locales cubren desconexiones y reposo del Mac.
     */
    private fun watchAlerts() {
        scope.launch {
            repo.snapshot.combine(repo.conn) { s, c -> s to c }.collect { (snap, conn) ->
                if (snap == null || conn.link != Link.CONNECTED) return@collect
                val pending = snap.requests.filter { it.status == "pending" }
                val fresh = pending.filter { seenRequests.add(it.id) }
                seenRequests.retainAll(pending.map { it.id }.toSet())
                val background = !ProcessLifecycleOwner.get().lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)
                // Con el permiso «Mostrar sobre otras apps», Android permite traer el dock al frente desde segundo plano.
                val cfg = settings.state.value
                if (background && cfg.popup && cfg.popupOverApps && fresh.any { it.kind != "idle" } && android.provider.Settings.canDrawOverlays(this@DockApp)) {
                    returnAfterDecision = true
                    try {
                        startActivity(Intent(this@DockApp, MainActivity::class.java)
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_REORDER_TO_FRONT))
                    } catch (_: Exception) {}
                }
                // Aviso emergente con botones (Permitir/Rechazar, opciones de una pregunta o abrir el dock). Con el dock a la vista se retira.
                com.nciautomation.dock.notif.DecisionNotifier.reconcile(this@DockApp, pending.map { it.id }.toSet(), all = !background)
                if (background) fresh.forEach { r ->
                    if (r.kind == "idle") notify(r.id.hashCode(), CH_AGENT, "${if (r.agent == "claude") "Claude" else "Codex"} · ${r.project}", tr("{0}. Abre el dock para ver el detalle.", r.title))
                    else com.nciautomation.dock.notif.DecisionNotifier.post(this@DockApp, r)
                }
                // Sesión terminada: con otra app delante, aviso flotante de 3 s (solo «Sesión finalizada» y el nombre).
                val ended = Alerts.finishedNow(snap.agents, System.currentTimeMillis() / 1000.0 + conn.clockOffsetSec, seenFinished)
                if (background && cfg.popupOverApps) ended.forEach { com.nciautomation.dock.notif.FloatingNotice.show(this@DockApp, tr("Sesión finalizada"), it.project) }
                usageAndDoneAlerts(snap, System.currentTimeMillis() / 1000.0 + conn.clockOffsetSec, conn.clockOffsetSec)
                TimerAlarms.sync(this@DockApp, snap.timers, conn.clockOffsetSec)
                snap.timers.filter { it.state == "finished" && it.alertOn != "mac" && System.currentTimeMillis() / 1000.0 + conn.clockOffsetSec - it.updatedAt < 120 }
                    .forEach { timerTone(it.id) }
            }
        }
    }

    /** La pantalla principal lo observa para salir del modo atenuado cuando hay un aviso. */
    val alertPulse = kotlinx.coroutines.flow.MutableStateFlow(0L)
    private val seenTurns = mutableSetOf<String>()
    private val seenFinished = mutableSetOf<String>()
    /** El dock se trajo al frente desde otra app para una decisión: al responder, vuelve a esa app. */
    @Volatile var returnAfterDecision = false
    private val batteryState by lazy { getSharedPreferences("battery", Context.MODE_PRIVATE) }
    private val sentLimits by lazy { getSharedPreferences("alerts", Context.MODE_PRIVATE) }

    private fun usageAndDoneAlerts(snap: DockSnapshot, macNow: Double, offset: Double) {
        val cfg = settings.state.value
        val pending = mutableListOf<Triple<Int, String, String>>()
        if (cfg.limitAlerts) {
            val before = sentLimits.all.mapNotNull { (k, v) -> (v as? String)?.let { k to it } }.toMap()
            val (alerts, after) = Alerts.limits(snap.usage.orEmpty(), before, macNow)
            if (after != before) sentLimits.edit().clear().apply { after.forEach { (k, v) -> putString(k, v) } }.apply()
            alerts.forEach { pending.add(Triple(("limit" + it.provider + it.window).hashCode(), limitTitle(it), limitText(it, macNow, offset))) }
        }
        if (cfg.batteryAlert) {
            val sent = batteryState.getBoolean("sent", false)
            val (percent, after) = Alerts.lowBattery(snap.metrics, sent, macNow)
            if (after != sent) batteryState.edit().putBoolean("sent", after).apply()
            if (percent != null) pending.add(Triple("macbattery".hashCode(), tr("Batería del Mac al {0} %", percent), tr("Conecta el cargador")))
        }
        Alerts.finishedTurns(snap.agents, cfg.doneAlertMin * 60, macNow, seenTurns).forEach { a ->
            val name = if (a.agent == "claude") "Claude" else "Codex"
            pending.add(Triple(("done" + a.key).hashCode(), tr("{0} terminó · {1}", name, a.project), tr("Trabajó {0} min", ((a.turnSec ?: 0.0) / 60).toInt().coerceAtLeast(1))))
        }
        if (pending.isNotEmpty()) announce(pending)
    }

    private fun limitTitle(a: LimitAlert) = tr("{0} · {1}: {2} % usado", if (a.provider == "claude") "Claude" else "Codex", com.nciautomation.dock.ui.usageLabel(a.window), a.usedPercent)

    private fun limitText(a: LimitAlert, macNow: Double, offset: Double): String {
        val reset = a.resetsAt ?: return tr("Hora de reinicio no informada")
        val pattern = if (reset - macNow < 86_400) "h:mm a" else "EEE d, h:mm a"
        return tr("Se reinicia: ") + java.text.SimpleDateFormat(pattern, I18n.locale).format(java.util.Date(((reset - offset) * 1000).toLong()))
    }

    /**
     * Cada aviso queda además como notificación (no se pierde si la pantalla está atenuada o se pisa el mensaje),
     * se despierta el dock y en pantalla se juntan todos en un solo mensaje.
     */
    private fun announce(items: List<Triple<Int, String, String>>) {
        items.forEach { (id, title, text) -> notify(id, CH_AGENT, title, text) }
        alertPulse.value = System.currentTimeMillis()
        repo.showToast(items.joinToString("\n") { "${it.second} — ${it.third}" }, true)
        val cfg = settings.state.value
        if (cfg.chime) try {
            val tg = android.media.ToneGenerator(android.media.AudioManager.STREAM_NOTIFICATION, 60)
            tg.startTone(android.media.ToneGenerator.TONE_PROP_BEEP2, 300)
            android.os.Handler(mainLooper).postDelayed({ tg.release() }, 800)
        } catch (_: Exception) {}
        if (cfg.vibrate) try {
            @Suppress("DEPRECATION")
            getSystemService(android.os.Vibrator::class.java)?.vibrate(android.os.VibrationEffect.createOneShot(250, android.os.VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (_: Exception) {}
    }

    fun notify(id: Int, channel: String, title: String, text: String) {
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
        val n = NotificationCompat.Builder(this, channel)
            .setSmallIcon(R.drawable.ic_dock)
            .setContentTitle(title).setContentText(text)
            .setContentIntent(open).setAutoCancel(true)
            .setCategory(if (channel == CH_TIMER) NotificationCompat.CATEGORY_ALARM else NotificationCompat.CATEGORY_STATUS)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(NotificationCompat.Builder(this, channel).setSmallIcon(R.drawable.ic_dock).setContentTitle(tr("NCI Dock")).build())
            .build()
        try { getSystemService(NotificationManager::class.java).notify(id, n) } catch (_: SecurityException) {}
    }

    companion object {
        const val CH_LINK = "link"
        const val CH_AGENT = "agents"
        const val CH_TIMER = "timers"
    }
}

/**
 * Alarma local por temporizador con hora de vencimiento: si el Mac duerme o se pierde el Wi‑Fi,
 * el dock avisa igualmente. Solo cuando el temporizador pide aviso en el dock (alertOn dock|both),
 * así no se duplica con el Mac.
 */
object TimerAlarms {
    private val scheduled = mutableMapOf<String, Long>()

    fun sync(ctx: Context, timers: List<DockTimer>, offsetSec: Double) {
        val am = ctx.getSystemService(AlarmManager::class.java)
        val wanted = timers.filter { it.state == "running" && it.endsAt != null && it.alertOn != "mac" }
        val wantedIds = wanted.map { it.id }.toSet()
        (scheduled.keys - wantedIds).toList().forEach { id -> am.cancel(pi(ctx, id, "")); scheduled.remove(id) }
        wanted.forEach { t ->
            val at = ((t.endsAt!! - offsetSec) * 1000).toLong()
            if (scheduled[t.id] == at || at < System.currentTimeMillis() - 5000) return@forEach
            val p = pi(ctx, t.id, t.label)
            if (Build.VERSION.SDK_INT >= 31 && !am.canScheduleExactAlarms()) am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p)
            else am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, at, p)
            scheduled[t.id] = at
            android.util.Log.i("NCIDock", "alarma local programada en ${(at - System.currentTimeMillis()) / 1000} s")
        }
    }

    private fun pi(ctx: Context, id: String, label: String) = PendingIntent.getBroadcast(
        ctx, id.hashCode(), Intent(ctx, TimerReceiver::class.java).putExtra("label", label).putExtra("id", id),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)
}

class TimerReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val label = intent.getStringExtra("label")?.let { tr(it) } ?: tr("Temporizador")
        val app = ctx.applicationContext as DockApp
        app.timerTone(intent.getStringExtra("id") ?: "")
        app.notify(("t" + intent.getStringExtra("id")).hashCode(), DockApp.CH_TIMER,
            "⏱ $label", tr("Tiempo cumplido"))
    }
}

/** Mantiene la conexión con el Mac mientras otra app (Claude, ChatGPT) está delante. */
class DockService : Service() {
    override fun onBind(i: Intent?): IBinder? = null
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val n: Notification = NotificationCompat.Builder(this, DockApp.CH_LINK)
            .setSmallIcon(R.drawable.ic_dock).setContentTitle(tr("NCI Dock conectado con el Mac"))
            .setContentText(tr("Toca para volver al dock")).setOngoing(true)
            .setContentIntent(PendingIntent.getActivity(this, 1, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE))
            .build()
        val type = if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        ServiceCompat.startForeground(this, 7, n, type)
        (application as DockApp).repo.start()
        return START_STICKY
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            try { ctx.startForegroundService(Intent(ctx, DockService::class.java)) } catch (_: Exception) {}
        }
    }
}
