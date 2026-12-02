package com.nciautomation.dock.ui

import androidx.compose.foundation.layout.FlowRow
import com.nciautomation.dock.data.I18n
import com.nciautomation.dock.data.tr
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nciautomation.dock.BuildConfig
import com.nciautomation.dock.DockApp
import com.nciautomation.dock.data.DockSettings
import com.nciautomation.dock.net.AgentSession
import com.nciautomation.dock.net.AgendaEvent
import com.nciautomation.dock.net.ClientCommand
import com.nciautomation.dock.net.DecisionRecord
import java.text.SimpleDateFormat
import java.util.Date

// MARK: historial

fun outcomeText(r: DecisionRecord): String {
    val where = when (r.via) { "dock" -> tr("en el dock"); "mac" -> tr("en el Mac"); else -> tr("en la app") }
    return when (r.outcome) {
        "allowed" -> tr("Aprobado {0}", where)
        "denied" -> tr("Rechazado {0}", where)
        "answered" -> tr("Respondido {0}", where)
        "expired" -> tr("Venció sin respuesta")
        // La app oficial no informa qué se eligió.
        else -> tr("Cerrado en la app (sin saber la respuesta)")
    }
}

@Composable
fun HistoryDialog(ui: Ui, onClose: () -> Unit) {
    val live by ui.app.repo.history.collectAsState()
    val records = if (ui.demo) emptyList() else live
    if (!ui.demo) LaunchedEffect(Unit) { ui.app.repo.requestHistory() }
    DockDialog(onDismissRequest = onClose,
        title = { Text(tr("Historial de decisiones")) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                when {
                    records == null -> Text(if (ui.stale) tr("Sin conexión con el Mac.") else tr("Cargando…"), color = C.text2, fontSize = 15.sp)
                    records.isEmpty() -> Text(tr("Todavía no hay decisiones registradas."), color = C.text2, fontSize = 15.sp)
                    else -> records.forEach { r ->
                        val color = when (r.outcome) { "allowed", "answered" -> C.green; "denied" -> C.red; else -> C.text3 }
                        Column(Modifier.fillMaxWidth().background(C.surface2, RoundedCornerShape(12.dp)).padding(horizontal = 10.dp, vertical = 6.dp)) {
                            Row {
                                Text("${if (r.agent == "claude") "Claude" else "Codex"} · ${r.project}", color = C.text, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                                Text(SimpleDateFormat("d MMM, h:mm a", I18n.locale).format(Date(((r.at - ui.conn.clockOffsetSec) * 1000).toLong())), color = C.text3, fontSize = 12.sp)
                            }
                            Text("${r.title}: ${r.summary}", color = C.text2, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(outcomeText(r), color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                }
            }
        },
        confirmButton = { DialogButton(onClose) { Text(tr("Cerrar"), color = C.cyan) } })
}

// MARK: detener agente

fun canStop(a: AgentSession) = a.state == "working" && (a.surface == null || a.surface == "desktop")

@Composable
fun StopDialog(ui: Ui, agent: String, onClose: () -> Unit) {
    val name = if (agent == "claude") "Claude" else "Codex"
    DockDialog(onDismissRequest = onClose,
        title = { Text(tr("¿Detener a {0}?", name)) },
        text = { Text(tr("Se pulsa Esc en la conversación que esté ABIERTA en la app de {0}, que puede no ser la de esta tarjeta. ", name) +
            tr("Función experimental: comprueba en el Mac que se detuvo."), color = C.text2, fontSize = 15.sp) },
        confirmButton = { DialogButton({ onClose(); ui.send(ClientCommand("session", agent = agent, op = "interrupt")) }, Modifier.heightIn(min = 48.dp)) {
            Text(tr("Detener"), color = C.red, fontSize = 17.sp, fontWeight = FontWeight.Bold) } },
        dismissButton = { DialogButton(onClose, Modifier.heightIn(min = 48.dp)) { Text(tr("Cancelar"), color = C.text2, fontSize = 17.sp) } })
}

// MARK: controles según la app

/** La reunión se puede abrir desde 10 minutos antes hasta que termina. */
fun joinableNow(ev: AgendaEvent?, macNow: Double): Boolean = ev?.joinable == true && ev.start - macNow <= 600 && ev.end > macNow

@Composable
fun ContextStrip(ui: Ui, modifier: Modifier = Modifier) {
    val ctx = ui.snap?.context
    val tick = minuteTick()
    val join = joinableNow(ui.snap?.agenda?.next, tick / 1000.0 + ui.conn.clockOffsetSec)
    if (ctx == null && !join) return
    Panel(modifier.fillMaxWidth().alpha(if (ui.stale) 0.5f else 1f), pad = 8.dp) {
        Label(ctx?.title?.let { tr(it) } ?: tr("Reunión"), C.text)
        Row(Modifier.padding(top = 4.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            if (join) PrimaryButton(tr("Unirse a la reunión"), color = C.cyan, enabled = !ui.stale) { ui.send(ClientCommand("join")) }
            ctx?.buttons?.forEach { b ->
                SecondaryButton(tr(b.label), Modifier.heightIn(min = 48.dp), compact = true) {
                    if (!ui.stale) ui.send(ClientCommand("context", appKey = ctx.id, op = b.id))
                }
            }
        }
    }
}

// MARK: avisos y diagnóstico (Ajustes)

@OptIn(androidx.compose.foundation.layout.ExperimentalLayoutApi::class)
@Composable
fun AlertsSection(app: DockApp, s: DockSettings) {
    Section(tr("Avisos")) {
        ToggleRow(tr("Avisar cuando la batería del Mac baje al 20 %"), tr("Solo si no está conectado al cargador."), s.batteryAlert) { v -> app.settings.update { it.copy(batteryAlert = v) } }
        ToggleRow(tr("Avisar al llegar al 80 % y 95 % del límite"), tr("Incluye la hora de reinicio."), s.limitAlerts) { v -> app.settings.update { it.copy(limitAlerts = v) } }
        Text(tr("Avisar cuando termine un trabajo de al menos:"), color = C.text, fontSize = 16.sp, modifier = Modifier.padding(top = 6.dp))
        FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0 to tr("No avisar"), 1 to "1 min", 3 to "3 min", 10 to "10 min").forEach { (m, l) ->
                if (s.doneAlertMin == m) PrimaryButton(l) {} else SecondaryButton(l, compact = true) { app.settings.update { it.copy(doneAlertMin = m) } }
            }
        }
        Text(tr("Usan el sonido y la vibración que elijas para las decisiones."), color = C.text3, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
    }
}

@Composable
fun DiagnosticsSection(app: DockApp) {
    val conn by app.repo.conn.collectAsState()
    val snap by app.repo.snapshot.collectAsState()
    val diag by app.repo.diagnostics.collectAsState()
    val pairing = app.repo.pairing.load()
    fun at(ms: Long) = if (ms <= 0) "—" else SimpleDateFormat("d MMM, h:mm:ss a", I18n.locale).format(Date(ms))
    Section(tr("Diagnóstico de la conexión")) {
        val rows = listOf(
            tr("Estado") to linkText(conn.link),
            tr("Medio") to when (conn.via) { "usb" -> tr("Cable USB"); "wifi" -> "Wi‑Fi"; "bluetooth" -> "Bluetooth"; else -> "—" },
            tr("Respuesta") to if (conn.latencyMs >= 0) "${conn.latencyMs} ms" else "—",
            tr("IP guardada del Mac") to (pairing?.let { "${it.host}:${it.port}" } ?: "—"),
            tr("IP del teléfono en la red") to (app.repo.lanAddress() ?: tr("sin Wi‑Fi")),
            tr("Conectado desde") to if (conn.link == com.nciautomation.dock.data.Link.CONNECTED) at(diag.connectedSince) else "—",
            tr("Conexiones desde que se abrió la app") to diag.connections.toString(),
            tr("Último error") to (diag.lastError?.let { "$it · ${at(diag.lastErrorAt)}" } ?: tr("ninguno")),
            tr("App del teléfono") to "${BuildConfig.VERSION_NAME} · Android ${Build.VERSION.RELEASE}",
            tr("App del Mac") to (snap?.helperVersion ?: if (snap == null) tr("sin conexión") else tr("anterior a la 0.6")),
        )
        rows.forEach { (label, value) ->
            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp), verticalAlignment = Alignment.Top) {
                Text(label, color = C.text3, fontSize = 14.sp, modifier = Modifier.weight(0.42f))
                Spacer(Modifier.width(8.dp))
                Text(value, color = C.text, fontSize = 14.sp, modifier = Modifier.weight(0.58f))
            }
        }
    }
}
