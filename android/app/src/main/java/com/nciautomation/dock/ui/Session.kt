package com.nciautomation.dock.ui

import com.nciautomation.dock.data.trMark
import com.nciautomation.dock.data.tr
import com.nciautomation.dock.data.I18n
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nciautomation.dock.net.AgentSession
import com.nciautomation.dock.net.ClientCommand
import com.nciautomation.dock.net.ProviderUsage
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date

fun effortName(level: String) = when (level) { "low" -> tr("bajo"); "medium" -> tr("medio"); "high" -> tr("alto"); "xhigh" -> tr("muy alto"); "max" -> tr("máximo"); else -> level }
fun modeName(mode: String?) = when (mode) {
    "default" -> tr("Preguntar"); "acceptEdits" -> tr("Aceptar ediciones"); "plan" -> tr("Plan"); "auto" -> tr("Automático")
    "bypassPermissions" -> tr("Omitir permisos"); "dontAsk" -> tr("No preguntar"); null -> "—"; else -> mode
}

/**
 * Panel de la sesión: usa los atajos y comandos documentados de la app de Claude o Codex. Actúa sobre la
 * conversación que esté ABIERTA en el Mac; no hay una API para elegirla desde fuera.
 */
@Composable
fun SessionSheet(ui: Ui, agent: String, session: AgentSession?, onClose: () -> Unit) {
    val name = if (agent == "claude") "Claude" else "Codex"
    var menu by remember { mutableStateOf<String?>(null) }
    var opened by remember { mutableLongStateOf(0L) }
    var stopping by remember { mutableStateOf(false) }
    if (stopping) StopDialog(ui, agent) { stopping = false }
    LaunchedEffect(opened) { if (opened > 0) { delay(25_000); menu = null } }
    val live = ui.snap?.agents?.firstOrNull { it.key == session?.key } ?: session
    val bypass = ui.snap?.allowBypass == true
    val usable = !ui.stale
    fun op(o: String) = ui.send(ClientCommand("session", agent = agent, op = o))
    fun openMenu(o: String, title: String) { op(o); menu = title; opened = System.currentTimeMillis() }

    DockDialog(onDismissRequest = onClose,
        title = {
            val facts = listOfNotNull(live?.mode?.let { modeName(it) }, live?.effort?.let { tr("esfuerzo {0}", effortName(it)) }, live?.model)
            Column {
                Text(tr("Sesión de {0}", name) + (live?.let { " · ${it.project}" } ?: ""), maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text((if (facts.isNotEmpty()) facts.joinToString(" · ") + " — " else "") + tr("actúa sobre la conversación abierta en el Mac"),
                    color = C.amber, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val m = menu
                if (m != null) {
                    Text(tr("{0}: elige con el número que ves en el Mac, o con las flechas.", m), color = C.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    (1..9).chunked(if (isPortrait()) 3 else 9).forEach { row ->
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            row.forEach { n -> SecondaryButton("$n", Modifier.weight(1f), compact = true) { op("$n"); menu = null } }
                        }
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        SecondaryButton("↑", Modifier.weight(1f), compact = true) { op("up") }
                        SecondaryButton("↓", Modifier.weight(1f), compact = true) { op("down") }
                        SecondaryButton(tr("Intro ↵"), Modifier.weight(1.4f), color = C.cyan, compact = true) { op("enter"); menu = null }
                        SecondaryButton("Esc", Modifier.weight(1f), compact = true) { op("escape"); menu = null }
                    }
                } else {
                    Row(Modifier.alpha(if (usable) 1f else 0.4f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SecondaryButton(tr("Modelo"), Modifier.weight(1f), compact = true) { if (usable) openMenu("model", tr("Modelo")) }
                        SecondaryButton(if (agent == "claude") tr("Esfuerzo") else tr("Razonamiento"), Modifier.weight(1.2f), compact = true) { if (usable) openMenu("effort", tr("Razonamiento")) }
                        if (agent == "claude") SecondaryButton(tr("Modo"), Modifier.weight(1f), color = if (bypass) C.text else C.text3, compact = true) {
                            if (usable && bypass) openMenu("mode", tr("Modo de permisos")) else ui.app.repo.showToast(tr("En el Mac: Integraciones › «Cambiar modo desde el dock»"), false)
                        }
                    }
                    val compact: @Composable (Modifier) -> Unit = { m -> SecondaryButton(tr("Compactar sesión"), m, color = C.cyan, compact = true) { if (usable) op("compact") } }
                    val remote: @Composable (Modifier) -> Unit = { m ->
                        if (agent == "claude") SecondaryButton(tr("Control remoto (celular)"), m, color = C.cyan, compact = true) { if (usable) op("remote-control") }
                    }
                    if (isPortrait()) Column(Modifier.alpha(if (usable) 1f else 0.4f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        compact(Modifier.fillMaxWidth()); remote(Modifier.fillMaxWidth())
                    } else Row(Modifier.alpha(if (usable) 1f else 0.4f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        compact(Modifier.weight(1f)); remote(Modifier.weight(1.3f))
                    }
                    if (usable && live != null && canStop(live)) SecondaryButton(tr("■ Detener la respuesta en curso"), Modifier.fillMaxWidth(), color = C.red, compact = true) { stopping = true }
                    val awake = ui.snap?.keepAwake == true
                    val narrow = isPortrait()
                    SecondaryButton(if (!awake) tr("Mantener el Mac despierto") else if (narrow) tr("● Siempre despierto") else tr("● Mac siempre despierto: activado (tocar para apagar)"), Modifier.fillMaxWidth(),
                        color = if (awake) C.green else C.text, compact = true) { if (usable) ui.send(ClientCommand("keepawake", level = if (awake) 0 else 1)) }
                    if (agent == "claude" && !bypass) Text(tr("Para cambiar de modo sin habilitar nada: elige el modo al aprobar una solicitud."), color = C.text3, fontSize = 12.sp)
                }
            }
        },
        confirmButton = { DialogButton(onClose) { Text(tr("Cerrar"), color = C.cyan) } },
        dismissButton = if (menu == null) null else ({ DialogButton({ ui.send(ClientCommand("session", agent = agent, op = "escape")); menu = null }) { Text(tr("Cancelar menú")) } }),
    )
}

// MARK: Límites

private fun resetText(at: Double?, offset: Double, tick: Long): String {
    if (at == null) return ""
    val left = at - (tick / 1000.0 + offset)
    return when {
        left <= 0 -> tr("reiniciando")
        left < 3600 -> tr("en {0} min", (left / 60).toInt())
        left < 86_400 -> tr("en {0} h {1} min", (left / 3600).toInt(), ((left % 3600) / 60).toInt())
        else -> SimpleDateFormat("EEE d, h:mm a", I18n.locale).format(Date(((at - offset) * 1000).toLong()))
    }
}

private val MAC_LABELS = listOf(trMark("5 horas"), trMark("Semanal"), trMark("Ventana"))

/** El Mac envía el nombre de cada ventana siempre igual (sirve de identificador); se traduce solo al mostrarlo. */
fun usageLabel(raw: String): String {
    Regex("Semanal · (.+)").matchEntire(raw)?.let { return tr("Semanal · {0}", it.groupValues[1]) }
    Regex("(\\d+) días").matchEntire(raw)?.let { return tr("{0} días", it.groupValues[1]) }
    Regex("(\\d+) horas").matchEntire(raw)?.let { return tr("{0} horas", it.groupValues[1]) }
    return tr(raw)
}

private fun usageColor(p: Double) = if (p >= 90) C.red else if (p >= 70) C.amber else C.cyan

@Composable
private fun UsageRows(ui: Ui, u: ProviderUsage?, provider: String, maxRows: Int, compact: Boolean, tick: Long) {
    val name = if (provider == "claude") "Claude" else "Codex"
    if (u == null || u.windows.isEmpty()) {
        Text("$name: " + (u?.error ?: tr("leyendo…")), color = C.text3, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        return
    }
    u.windows.take(maxRows).forEach { w ->
        Column(Modifier.padding(top = if (compact) 3.dp else 5.dp)) {
            Row(verticalAlignment = Alignment.Bottom) {
                Text("$name · ${usageLabel(w.label)}", color = C.text2, fontSize = if (compact) 11.sp else 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                Text("${w.usedPercent.toInt()}%", color = if (w.usedPercent >= 70) usageColor(w.usedPercent) else C.text, fontSize = if (compact) 12.sp else 14.sp, fontWeight = FontWeight.ExtraBold, style = Tabular)
            }
            StackBar(listOf((w.usedPercent / 100).toFloat() to usageColor(w.usedPercent)), Modifier.fillMaxWidth().padding(top = 1.dp).height(if (compact) 4.dp else 6.dp))
            if (!compact) Text(tr("Se reinicia {0}", resetText(w.resetsAt, ui.conn.clockOffsetSec, tick)), color = C.text3, fontSize = 10.sp, maxLines = 1)
        }
    }
}

private fun readAge(ui: Ui, list: List<ProviderUsage>): String {
    val oldest = list.filter { it.windows.isNotEmpty() }.minOfOrNull { it.readAt } ?: return ""
    return ago(oldest, ui.conn.clockOffsetSec)
}

/** Widget de Inicio: 5 horas y semanal de los dos, en poco espacio. */
@Composable
fun UsageWidget(ui: Ui, modifier: Modifier) {
    val tick = minuteTick()
    val list = ui.snap?.usage.orEmpty()
    Panel(modifier.clickable { ui.send(ClientCommand("usage")) }, pad = 10.dp) {
        Row { Label(tr("Límites")); Spacer(Modifier.weight(1f)); Text(readAge(ui, list), color = C.text3, fontSize = 10.sp, maxLines = 1) }
        UsageRows(ui, list.firstOrNull { it.provider == "claude" }, "claude", 2, true, tick)
        UsageRows(ui, list.firstOrNull { it.provider == "codex" }, "codex", 2, true, tick)
    }
}

/** Panel completo con hora de reinicio de cada ventana. */
@Composable
fun UsagePanel(ui: Ui, modifier: Modifier) {
    val tick = minuteTick()
    val list = ui.snap?.usage.orEmpty()
    Panel(modifier, pad = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label(tr("Límites de uso"), C.text); Spacer(Modifier.weight(1f))
            Text(readAge(ui, list) + "  ↻", color = C.cyan, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.clickable { ui.send(ClientCommand("usage")) }.padding(6.dp))
        }
        Row(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Column(Modifier.weight(1f)) { UsageRows(ui, list.firstOrNull { it.provider == "claude" }, "claude", 3, false, tick) }
            Column(Modifier.weight(1f)) { UsageRows(ui, list.firstOrNull { it.provider == "codex" }, "codex", 3, false, tick) }
        }
        list.mapNotNull { u -> u.error?.takeIf { u.windows.isNotEmpty() }?.let { tr("{0}: dato anterior ({1})", u.provider, it) } }.forEach { Text(it, color = C.amber, fontSize = 10.sp, maxLines = 1) }
    }
}
