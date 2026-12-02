package com.nciautomation.dock.widget

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import com.nciautomation.dock.DockApp
import com.nciautomation.dock.MainActivity
import com.nciautomation.dock.R
import com.nciautomation.dock.data.ConnState
import com.nciautomation.dock.data.DockRepository
import com.nciautomation.dock.data.Link
import com.nciautomation.dock.data.tr
import com.nciautomation.dock.net.DockSnapshot
import com.nciautomation.dock.notif.DecisionActions
import com.nciautomation.dock.notif.DecisionReceiver
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Widgets de la pantalla de inicio. Se redibujan cuando cambia lo que muestran, no por reloj. */
class DecisionsWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) = DockWidgets.refresh(ctx)
}
class MacWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) = DockWidgets.refresh(ctx)
}
class MediaWidget : AppWidgetProvider() {
    override fun onUpdate(ctx: Context, m: AppWidgetManager, ids: IntArray) = DockWidgets.refresh(ctx)
}

object DockWidgets {
    private var last = ""
    private var job: Job? = null

    /** Observa el estado y, si hay widgets puestos y cambió algo visible, los redibuja (con un breve margen para juntar cambios). */
    fun watch(app: DockApp, repo: DockRepository, scope: CoroutineScope) {
        scope.launch {
            repo.snapshot.combine(repo.conn) { s, c -> s to c }.collect { (s, c) ->
                val key = signature(s, c)
                if (key == last) return@collect
                job?.cancel()
                job = scope.launch { delay(600); last = key; refresh(app) }
            }
        }
    }

    private fun signature(s: DockSnapshot?, c: ConnState): String {
        val pending = s?.requests?.filter { it.status == "pending" && it.kind != "idle" }?.joinToString(",") { it.id } ?: ""
        val m = s?.metrics
        val md = s?.media
        val working = s?.agents?.count { it.state == "running" || it.state == "working" } ?: 0
        return listOf(c.link, s?.macName, pending, working, m?.batteryPercent, m?.charging, m?.cpuPercent?.toInt(), m?.memoryUsedPercent?.toInt(), md?.title, md?.playing).joinToString("|")
    }

    fun refresh(ctx: Context) {
        val app = ctx.applicationContext as? DockApp ?: return
        val mgr = AppWidgetManager.getInstance(app)
        val snap = app.repo.snapshot.value
        val conn = app.repo.conn.value
        fun ids(c: Class<*>) = mgr.getAppWidgetIds(ComponentName(app, c))
        ids(DecisionsWidget::class.java).takeIf { it.isNotEmpty() }?.let { mgr.updateAppWidget(it, decisions(app, snap, conn)) }
        ids(MacWidget::class.java).takeIf { it.isNotEmpty() }?.let { mgr.updateAppWidget(it, mac(app, snap, conn)) }
        ids(MediaWidget::class.java).takeIf { it.isNotEmpty() }?.let { mgr.updateAppWidget(it, media(app, snap, conn)) }
    }

    private fun openApp(ctx: Context) = PendingIntent.getActivity(ctx, 0,
        Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT)

    private fun statusText(snap: DockSnapshot?, conn: ConnState): String = when {
        conn.link == Link.CONNECTED && snap != null -> "● " + snap.macName
        conn.link == Link.MAC_SLEEPING -> tr("Mac en reposo")
        conn.link == Link.UNPAIRED -> tr("Sin emparejar")
        else -> tr("Sin conexión")
    }

    private fun decisions(ctx: Context, snap: DockSnapshot?, conn: ConnState): RemoteViews {
        val v = RemoteViews(ctx.packageName, R.layout.widget_decisions)
        v.setOnClickPendingIntent(R.id.w_root, openApp(ctx))
        v.setTextViewText(R.id.w_status, statusText(snap, conn))
        val live = conn.link == Link.CONNECTED && snap != null
        val pending = if (live) snap!!.requests.filter { it.status == "pending" && it.kind != "idle" } else emptyList()
        val buttons = listOf(R.id.w_b1, R.id.w_b2, R.id.w_b3)
        buttons.forEach { v.setViewVisibility(it, View.GONE) }
        val r = pending.firstOrNull()
        if (r == null) {
            val working = snap?.agents?.count { it.state == "running" || it.state == "working" } ?: 0
            v.setTextViewText(R.id.w_head, if (!live) tr("Sin conexión con el Mac") else if (working > 0) tr("{0} sesiones trabajando", working) else tr("Todo en calma"))
            v.setTextViewText(R.id.w_body, if (live) tr("Nada pendiente. Aquí aparecerán los permisos y preguntas de Claude y Codex.") else tr("Toca para abrir NCI Dock."))
            return v
        }
        val agent = if (r.agent == "claude") "Claude" else "Codex"
        v.setTextViewText(R.id.w_head, "$agent · ${r.project}" + if (pending.size > 1) "  (+${pending.size - 1})" else "")
        v.setTextViewText(R.id.w_body, DecisionActions.brief(r))
        DecisionActions.specs(r).take(3).forEachIndexed { i, s ->
            val id = buttons[i]
            v.setViewVisibility(id, View.VISIBLE)
            v.setTextViewText(id, s.label)
            v.setInt(id, "setBackgroundResource", if (s.value == "deny") R.drawable.widget_btn_danger else R.drawable.widget_btn)
            v.setOnClickPendingIntent(id, DecisionActions.intent(ctx, r, s))
        }
        return v
    }

    private fun mac(ctx: Context, snap: DockSnapshot?, conn: ConnState): RemoteViews {
        val v = RemoteViews(ctx.packageName, R.layout.widget_mac)
        v.setOnClickPendingIntent(R.id.w_root, openApp(ctx))
        v.setTextViewText(R.id.w_head, snap?.macName ?: "Mac")
        v.setTextViewText(R.id.w_status, statusText(snap, conn))
        val m = snap?.metrics
        if (m == null || conn.link != Link.CONNECTED) {
            v.setTextViewText(R.id.w_big, "—"); v.setTextViewText(R.id.w_body, tr("Sin datos del Mac")); return v
        }
        v.setTextViewText(R.id.w_big, m.batteryPercent?.let { (if (m.charging == true) "⚡ " else "") + "$it %" } ?: "—")
        v.setTextViewText(R.id.w_body, tr("CPU {0} %  ·  Memoria {1} %", m.cpuPercent.toInt(), m.memoryUsedPercent.toInt()))
        return v
    }

    private fun media(ctx: Context, snap: DockSnapshot?, conn: ConnState): RemoteViews {
        val v = RemoteViews(ctx.packageName, R.layout.widget_media)
        v.setOnClickPendingIntent(R.id.w_root, openApp(ctx))
        val md = snap?.media
        val live = conn.link == Link.CONNECTED && md != null
        v.setTextViewText(R.id.w_head, if (live) md!!.title.ifBlank { tr("Nada sonando") } else statusText(snap, conn))
        v.setTextViewText(R.id.w_body, if (live) md!!.artist else tr("Toca para abrir NCI Dock."))
        v.setTextViewText(R.id.w_b2, if (live && md!!.playing) "⏸" else "▶")
        fun key(id: Int, k: String) = v.setOnClickPendingIntent(id, PendingIntent.getBroadcast(ctx, ("media|$k").hashCode(),
            Intent(ctx, DecisionReceiver::class.java).setAction(DecisionActions.A_MEDIA).putExtra(DecisionActions.X_VALUE, k), PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT))
        key(R.id.w_b1, "prev"); key(R.id.w_b2, "playpause"); key(R.id.w_b3, "next")
        return v
    }
}
