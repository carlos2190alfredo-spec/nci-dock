package com.nciautomation.dock.notif

import android.app.KeyguardManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.nciautomation.dock.DockApp
import com.nciautomation.dock.MainActivity
import com.nciautomation.dock.R
import com.nciautomation.dock.data.tr
import com.nciautomation.dock.net.ClientCommand
import com.nciautomation.dock.net.PendingRequest

/** Un botón que se puede ofrecer en un aviso o en un widget. [auth]: pide desbloquear el teléfono antes de ejecutarse. */
data class DecisionSpec(val label: String, val action: String?, val value: String? = null, val auth: Boolean = false)

/**
 * Qué botones corresponden a una solicitud. Una persona siempre toca el botón: nada se decide solo.
 * - Permiso: Rechazar y Permitir; si la acción es tan larga que se ve recortada, solo Rechazar (para aprobarla hay que verla entera).
 * - Pregunta de Claude con una sola pregunta de selección única: sus primeras opciones; lo demás, abriendo el dock.
 * - Cualquier otra cosa: solo abrir el dock.
 */
object DecisionActions {
    const val A_DECIDE = "com.nciautomation.dock.DECIDE"
    const val A_ANSWER = "com.nciautomation.dock.ANSWER"
    const val A_MEDIA = "com.nciautomation.dock.MEDIA"
    const val X_ID = "rid"
    const val X_VALUE = "v"

    /** Herramientas cuyo texto corto es la acción literal completa (el comando, la dirección). El resto se decide viendo la acción entera en el dock. */
    private val literalTools = setOf("Bash", "shell", "exec_command", "local_shell", "WebFetch")
    private const val MAX_SHOWN = 90   // cabe entero en el widget (3 líneas estrechas), sin saltos de línea que oculten el final

    /**
     * ¿Lo que se ve en un aviso o widget es la acción entera? Solo entonces se ofrece Permitir ahí.
     * El Mac recorta el resumen a 160 caracteres: aprobar un comando cuyo final no se ve permitiría esconder lo peligroso en la cola.
     */
    fun fullyShown(r: PendingRequest): Boolean =
        !r.partial && r.toolName in literalTools && r.summary.isNotBlank() && r.summary.length <= MAX_SHOWN && r.summary.none { it == '\n' || it == '\r' } && r.fullAction.contains(r.summary)

    fun specs(r: PendingRequest, maxAnswers: Int = 2): List<DecisionSpec> {
        val out = mutableListOf<DecisionSpec>()
        if (r.canDecideFromDock && r.kind == "permission") {
            out += DecisionSpec(tr("Rechazar"), A_DECIDE, "deny")
            if (fullyShown(r)) out += DecisionSpec(tr("Permitir"), A_DECIDE, "allow", auth = true)
        } else if (r.canDecideFromDock && r.kind == "question") {
            val q = r.questions?.singleOrNull()
            if (q != null && !q.multiSelect) q.options.take(maxAnswers).forEach { out += DecisionSpec(it.label.take(26), A_ANSWER, it.label, auth = true) }
        }
        out += DecisionSpec(tr("Abrir NCI Dock"), null)
        return out
    }

    fun intent(ctx: Context, r: PendingRequest, s: DecisionSpec): PendingIntent {
        val flags = PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        if (s.action == null) return PendingIntent.getActivity(ctx, r.id.hashCode(),
            Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP), flags)
        val i = Intent(ctx, DecisionReceiver::class.java).setAction(s.action).putExtra(X_ID, r.id).putExtra(X_VALUE, s.value)
        return PendingIntent.getBroadcast(ctx, ("${r.id}|${s.action}|${s.value}").hashCode(), i, flags)
    }

    /** Texto breve de la solicitud para mostrar (sin el comando completo). */
    fun brief(r: PendingRequest): String = (r.questions?.firstOrNull()?.question?.takeIf { r.kind == "question" } ?: r.summary).take(240)
}

/** Aviso emergente con botones para decidir sin abrir el dock. El contenido solo se ve con el teléfono desbloqueado. */
object DecisionNotifier {
    private val posted = mutableMapOf<String, Int>()

    fun post(app: DockApp, r: PendingRequest, hint: String? = null) {
        val agent = if (r.agent == "claude") "Claude" else "Codex"
        val title = "$agent · ${r.project}"
        val head = if (r.kind == "question") tr("Pregunta") else tr("Pide permiso")
        val body = listOfNotNull(hint, "$head: ${DecisionActions.brief(r)}", if (r.kind == "permission" && !DecisionActions.fullyShown(r)) tr("Acción muy larga o con detalles: ábrela en el dock para verla entera y permitirla.") else null).joinToString("\n")
        val public = NotificationCompat.Builder(app, DockApp.CH_AGENT).setSmallIcon(R.drawable.ic_dock)
            .setContentTitle(tr("NCI Dock")).setContentText(tr("Un agente necesita tu decisión")).build()
        val b = NotificationCompat.Builder(app, DockApp.CH_AGENT)
            .setSmallIcon(R.drawable.ic_dock).setContentTitle(title).setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setContentIntent(DecisionActions.intent(app, r, DecisionSpec("", null)))
            .setAutoCancel(true).setCategory(NotificationCompat.CATEGORY_MESSAGE).setPriority(NotificationCompat.PRIORITY_HIGH)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE).setPublicVersion(public)
            .setOnlyAlertOnce(hint != null).setTimeoutAfter(585_000)
        DecisionActions.specs(r).forEach { s ->
            b.addAction(NotificationCompat.Action.Builder(0, s.label, DecisionActions.intent(app, r, s)).setAuthenticationRequired(s.auth).build())
        }
        val id = r.id.hashCode()
        try { app.getSystemService(NotificationManager::class.java).notify(id, b.build()); posted[r.id] = id } catch (_: SecurityException) {}
    }

    fun cancel(app: DockApp, requestId: String) {
        posted.remove(requestId)?.let { app.getSystemService(NotificationManager::class.java).cancel(it) }
    }

    /** Quita los avisos de solicitudes ya resueltas; con el dock a la vista (o [all]) quita todos. */
    fun reconcile(app: DockApp, stillPending: Set<String>, all: Boolean) {
        posted.keys.toList().filter { all || it !in stillPending }.forEach { cancel(app, it) }
    }
}

/** Recibe los toques de los botones del aviso y de los widgets. Comprueba que la solicitud siga pendiente antes de enviar nada. */
class DecisionReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, i: Intent) {
        val app = ctx.applicationContext as DockApp
        val value = i.getStringExtra(DecisionActions.X_VALUE) ?: return
        if (i.action == DecisionActions.A_MEDIA) {
            if (value in listOf("prev", "playpause", "next")) app.repo.send(ClientCommand("mediakey", key = value))
            return
        }
        val id = i.getStringExtra(DecisionActions.X_ID) ?: return
        val r = app.repo.snapshot.value?.requests?.firstOrNull { it.id == id && it.status == "pending" }
        if (r == null) { DecisionNotifier.cancel(app, id); return }
        val locked = ctx.getSystemService(KeyguardManager::class.java)?.isKeyguardLocked == true
        val cmd = when (i.action) {
            DecisionActions.A_DECIDE -> when {
                value == "deny" && r.canDecideFromDock && r.kind == "permission" -> ClientCommand("decision", requestId = id, decision = "deny")
                value == "allow" && r.canDecideFromDock && r.kind == "permission" && DecisionActions.fullyShown(r) && !locked -> ClientCommand("decision", requestId = id, decision = "allow")
                else -> null
            }
            DecisionActions.A_ANSWER -> {
                val q = r.questions?.singleOrNull()
                if (!locked && r.canDecideFromDock && q != null && !q.multiSelect && q.options.any { it.label == value }) ClientCommand("answer", requestId = id, answers = listOf(value)) else null
            }
            else -> null
        }
        if (cmd == null) { DecisionNotifier.post(app, r, tr("Desbloquea el teléfono o abre el dock para decidir.")); return }
        if (!app.repo.send(cmd)) DecisionNotifier.post(app, r, tr("No hay conexión con el Mac: abre el dock."))
        // Si se envió, el Mac confirma con la siguiente actualización y el aviso se retira solo.
    }
}
