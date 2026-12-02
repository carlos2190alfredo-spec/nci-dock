package com.nciautomation.dock.ui

import com.nciautomation.dock.data.tr
import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nciautomation.dock.net.ClientCommand
import com.nciautomation.dock.net.DayStats
import com.nciautomation.dock.net.DockAction

private val Purple = Color(0xFFB7A6FF)

@Composable
private fun BigNumber(value: String, unit: String, color: Color = C.text, size: Int = 34) {
    Row(verticalAlignment = Alignment.Bottom) {
        Text(value, color = color, fontSize = size.sp, fontWeight = FontWeight.ExtraBold, style = Tabular, maxLines = 1)
        Text(unit, color = C.text3, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 3.dp, bottom = (size / 6).dp), maxLines = 1)
    }
}

@Composable
private fun NoData(text: String) = Panel(Modifier.fillMaxSize()) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(text, color = C.text2, fontSize = 16.sp, textAlign = TextAlign.Center) }
}

// MARK: Agentes

@Composable
fun AgentsPage(ui: Ui, onPick: (String) -> Unit) {
    val days = ui.snap?.stats.orEmpty()
    val today = days.lastOrNull()
    val portrait = isPortrait()
    val stats: List<@Composable () -> Unit> = listOf(
        { SmallStat(duration(today?.projects?.sumOf { it.workingSec } ?: 0.0), tr("trabajando"), C.cyan) },
        { SmallStat(duration(today?.projects?.sumOf { it.waitingSec } ?: 0.0), tr("esperándote"), C.amber) },
        { SmallStat("${today?.approved ?: 0}", tr("aprobadas"), C.green) },
        { SmallStat("${today?.denied ?: 0}", tr("rechazadas"), C.red) },
        { SmallStat("${today?.elsewhere ?: 0}", tr("en la app")) },
    )
    val todayPanel: @Composable (Modifier) -> Unit = { m ->
        Panel(m) {
            Label(tr("Hoy"), C.text)
            Spacer(Modifier.weight(1f))
            stats.chunked(if (portrait) 3 else 5).forEach { row ->
                Row(Modifier.fillMaxWidth().padding(top = 3.dp), horizontalArrangement = Arrangement.SpaceBetween) { row.forEach { it() } }
            }
        }
    }
    if (portrait) Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AgentsPanel(ui, Modifier.fillMaxWidth().weight(0.5f), onPick)
        UsagePanel(ui, Modifier.fillMaxWidth().weight(0.3f))
        todayPanel(Modifier.fillMaxWidth().weight(0.2f))
    } else Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        AgentsPanel(ui, Modifier.weight(0.5f).fillMaxHeight(), onPick)
        Column(Modifier.weight(0.5f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            UsagePanel(ui, Modifier.fillMaxWidth().weight(0.58f))
            todayPanel(Modifier.fillMaxWidth().weight(0.42f))
        }
    }
}

// MARK: Sistema

@Composable
fun SystemPage(ui: Ui) {
    val m = ui.snap?.metrics
    val s = ui.snap?.system
    if (m == null || s == null) { NoData(tr("Sin métricas del Mac.\nConecta el dock con la versión 0.2 de NCI Dock en el Mac.")); return }
    val dim = if (ui.stale) 0.5f else 1f
    val cpu: @Composable (Modifier) -> Unit = { mod ->
        Panel(mod) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Label(tr("Procesador"), C.text); Spacer(Modifier.weight(1f))
                Text(if (ui.stale) tr("lectura {0}", hm((m.readAt * 1000).toLong())) else tr("{0} núcleos", s.cores.size), color = if (ui.stale) C.amber else C.text3, fontSize = 11.sp)
            }
            BigNumber("${m.cpuPercent.toInt()}", "%", if (m.cpuPercent >= 85) C.amber else C.text, 40)
            Sparkline(s.cpuHistory, C.cyan, Modifier.fillMaxWidth().weight(1f), max = 100.0)
            Text(tr("Historial · {0} lecturas", s.cpuHistory.size), color = C.text3, fontSize = 10.sp, modifier = Modifier.padding(top = 2.dp, bottom = 6.dp))
            CoreBars(s.cores, C.cyan, Modifier.fillMaxWidth().height(46.dp))
            Spacer(Modifier.height(8.dp))
            SecondaryButton(tr("Ver procesos"), Modifier.fillMaxWidth(), compact = true) {
                if (!ui.stale) { if (!ui.demo) ui.app.repo.requestProcesses(); ui.act.go(Screen.Processes) }
            }
        }
    }
    val memory: @Composable (Modifier) -> Unit = { mod ->
            Panel(mod) {
                Label(tr("Memoria · {0} GB", s.memTotalGB.toInt()))
                val (pl, pc) = when (m.memoryPressure) { "critical" -> tr("crítica") to C.red; "warning" -> tr("alta") to C.amber; else -> tr("normal") to C.green }
                BigNumber("${m.memoryUsedPercent.toInt()}", "%", C.text, 28)
                Text(tr("● Presión {0}", pl), color = pc, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.weight(1f))
                val total = s.memTotalGB.coerceAtLeast(1.0)
                StackBar(listOf((s.memAppGB / total).toFloat() to C.cyan, (s.memWiredGB / total).toFloat() to Purple, (s.memCompressedGB / total).toFloat() to C.amber),
                    Modifier.fillMaxWidth().height(8.dp))
                Row(Modifier.fillMaxWidth().padding(top = 4.dp), horizontalArrangement = Arrangement.SpaceBetween) {
                    Legend(C.cyan, tr("Apps %.1f").format(s.memAppGB)); Legend(Purple, tr("Fija %.1f").format(s.memWiredGB)); Legend(C.amber, tr("Compr. %.1f").format(s.memCompressedGB))
                }
            }
    }
    val network: @Composable (Modifier) -> Unit = { mod ->
            Panel(mod) {
                Label(tr("Red"))
                val d = rate(s.netDownBps); val u = rate(s.netUpBps)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    SmallStat("↓ ${d.first} ${d.second}", tr("descarga"), C.cyan); SmallStat("↑ ${u.first} ${u.second}", tr("subida"))
                }
                Sparkline(s.netHistory, C.cyan, Modifier.fillMaxWidth().weight(1f).padding(top = 8.dp))
            }
    }
    val battery: @Composable (Modifier) -> Unit = { mod ->
            Panel(mod) {
                Label(tr("Batería"))
                Spacer(Modifier.weight(1f))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    val pct = m.batteryPercent
                    Ring((pct ?: 0) / 100f, if ((pct ?: 100) <= 15) C.amber else C.green, 74.dp, 8.dp) {
                        Text(pct?.let { "$it%" } ?: "—", color = C.text, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold)
                    }
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(when { m.charging == true -> tr("Cargando"); m.onAC == true -> tr("En red"); else -> tr("En batería") }, color = C.text, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                        Text(tr("Salud {0}", s.batteryHealthPercent?.let { "$it%" } ?: "—"), color = C.text2, fontSize = 12.sp)
                        Text(tr("{0} ciclos", s.batteryCycles ?: "—"), color = C.text3, fontSize = 12.sp)
                    }
                }
                Spacer(Modifier.weight(1f))
            }
    }
    val disk: @Composable (Modifier) -> Unit = { mod ->
            Panel(mod) {
                Label(tr("Disco y estado"))
                val free = s.diskFreeGB; val total = s.diskTotalGB
                if (free != null && total != null && total > 0) {
                    BigNumber("${free.toInt()}", tr("GB libres"), C.text, 26)
                    StackBar(listOf(((total - free) / total).toFloat() to (if (free / total < 0.1) C.amber else Purple)), Modifier.fillMaxWidth().height(8.dp))
                    Text(tr("de {0} GB", total.toInt()), color = C.text3, fontSize = 11.sp, modifier = Modifier.padding(top = 3.dp))
                } else Text(tr("Sin lectura de disco."), color = C.text3, fontSize = 13.sp)
                Spacer(Modifier.weight(1f))
                val (tl, tc) = when (m.thermal) { "critical" -> tr("Temperatura crítica") to C.red; "serious" -> tr("Temperatura alta") to C.amber; "fair" -> tr("Temperatura moderada") to C.text2; else -> tr("Temperatura normal") to C.green }
                Text("● $tl", color = tc, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                Text(tr("Encendido hace {0} d {1} h", (m.uptimeSec / 86400).toInt(), ((m.uptimeSec % 86400) / 3600).toInt()), color = C.text3, fontSize = 11.sp)
            }
    }
    if (isPortrait()) Column(Modifier.fillMaxSize().alpha(dim).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val full = Modifier.fillMaxWidth()
        cpu(full.height(270.dp))
        memory(full.height(150.dp))
        network(full.height(150.dp))
        battery(full.height(140.dp))
        disk(full.height(150.dp))
    } else Row(Modifier.fillMaxSize().alpha(dim), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        cpu(Modifier.weight(0.4f).fillMaxHeight())
        Column(Modifier.weight(0.31f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            memory(Modifier.fillMaxWidth().weight(1f))
            network(Modifier.fillMaxWidth().weight(1f))
        }
        Column(Modifier.weight(0.29f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            battery(Modifier.fillMaxWidth().weight(1f))
            disk(Modifier.fillMaxWidth().weight(1f))
        }
    }
}

@Composable
private fun Legend(color: Color, text: String) = Row(verticalAlignment = Alignment.CenterVertically) {
    Dot(color, 6.dp); Spacer(Modifier.width(3.dp)); Text(text, color = C.text3, fontSize = 10.sp, maxLines = 1)
}

// MARK: Reproductor

@Composable
fun PlayerPage(ui: Ui) {
    val ctx = LocalContext.current
    val c = ui.snap?.controls
    val media = ui.snap?.media
    val allowed = c?.mediaKeysAllowed == true && !ui.stale
    val online = c != null && !ui.stale
    val portrait = isPortrait()
    val computer: @Composable (Modifier) -> Unit = { mod ->
        Panel(mod, pad = 14.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Ico.LAPTOP, C.cyan, 20.dp); Spacer(Modifier.width(7.dp)); Label("MacBook", C.text); Spacer(Modifier.weight(1f))
                if (!portrait) Text(tr("Controla lo que esté sonando: Música, YouTube y otras"), color = C.text3, fontSize = 11.sp, maxLines = 1)
            }
            Spacer(Modifier.weight(1f))
            val np = ui.snap?.nowPlaying
            Text(if (c != null && !c.mediaKeysAllowed) tr("Faltan las teclas multimedia") else media?.title ?: np?.title ?: np?.app ?: tr("Nada sonando en el Mac"),
                color = if (c != null && !c.mediaKeysAllowed) C.amber else C.text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold,
                maxLines = if (portrait) 3 else 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            Text(when {
                c != null && !c.mediaKeysAllowed -> tr("En el Mac: menú NCI Dock › Mandos del dock › Permitir teclas multimedia")
                media != null -> "${media.artist} · ${media.source}"
                np != null -> (if (np.playing) tr("▶ Sonando en ") else tr("❚❚ En pausa · ")) + np.app
                else -> tr("Pon algo en YouTube, Netflix, Spotify o cualquier app")
            }, color = C.text3, fontSize = 12.sp, maxLines = if (portrait) 3 else 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
            Spacer(Modifier.weight(1f))
            SkipButtons(ui, Modifier.padding(bottom = 8.dp))
            val canSeek = allowed && ui.snap?.nowPlaying != null
            val seek: @Composable (String, String, Modifier) -> Unit = { label, op, mod ->
                SecondaryButton(label, mod, color = if (canSeek) C.text else C.text3, compact = true) { if (canSeek) ui.send(ClientCommand("seek", op = op)) }
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp, Alignment.CenterHorizontally), verticalAlignment = Alignment.CenterVertically) {
                if (!portrait) seek(tr("« Atrás"), "back", Modifier.width(78.dp))
                RoundIconButton(Ico.PREV, 60.dp, false, allowed) { ui.send(ClientCommand("mediakey", key = "prev")) }
                RoundIconButton(playIcon(ui), 82.dp, true, allowed) { ui.send(ClientCommand("mediakey", key = "playpause")) }
                RoundIconButton(Ico.NEXT, 60.dp, false, allowed) { ui.send(ClientCommand("mediakey", key = "next")) }
                if (!portrait) seek(tr("Saltar »"), "forward", Modifier.width(78.dp))
            }
            if (portrait) Row(Modifier.fillMaxWidth().padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                seek(tr("« Atrás"), "back", Modifier.weight(1f)); seek(tr("Saltar »"), "forward", Modifier.weight(1f))
            }
            Spacer(Modifier.weight(1f))
            Row(verticalAlignment = Alignment.CenterVertically) {
                RoundIconButton(if (c?.outputMuted == true) Ico.MUTE else Ico.VOLUME, 48.dp, c?.outputMuted == true, online, filled = false) { ui.send(ClientCommand("mute")) }
                Spacer(Modifier.width(10.dp))
                var drag by remember { mutableFloatStateOf(-1f) }
                val level = if (drag >= 0) drag else (c?.volume ?: 0).toFloat()
                Slider(level, { drag = it }, valueRange = 0f..100f, enabled = online && c?.volume != null,
                    onValueChangeFinished = { if (drag >= 0) ui.send(ClientCommand("volume", level = drag.toInt())); drag = -1f },
                    colors = SliderDefaults.colors(thumbColor = C.text, activeTrackColor = C.cyan, inactiveTrackColor = C.surface2),
                    modifier = Modifier.weight(1f))
                Text(if (c?.volume == null) "—" else "${level.toInt()}", color = C.text, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, style = Tabular,
                    modifier = Modifier.width(40.dp), textAlign = TextAlign.End)
            }
        }
    }
    val phone: @Composable (Modifier) -> Unit = { mod ->
        Panel(mod, pad = 14.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) { Icon(Ico.PHONE, C.cyan, 20.dp); Spacer(Modifier.width(7.dp)); Label(tr("Este teléfono"), C.text) }
            Text(tr("Lo que suene en este teléfono"), color = C.text3, fontSize = 11.sp)
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
                RoundIconButton(Ico.PREV, 52.dp, false) { PhoneMedia.key(ctx, KeyEvent.KEYCODE_MEDIA_PREVIOUS) }
                RoundIconButton(Ico.PLAYPAUSE, 64.dp, true) { PhoneMedia.key(ctx, KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE) }
                RoundIconButton(Ico.NEXT, 52.dp, false) { PhoneMedia.key(ctx, KeyEvent.KEYCODE_MEDIA_NEXT) }
            }
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton(tr("Vol −"), Modifier.weight(1f), compact = true) { PhoneMedia.volume(ctx, false) }
                SecondaryButton(tr("Vol +"), Modifier.weight(1f), compact = true) { PhoneMedia.volume(ctx, true) }
            }
        }
    }
    if (portrait) Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        computer(Modifier.fillMaxWidth().weight(0.66f))
        phone(Modifier.fillMaxWidth().weight(0.34f))
    } else Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        computer(Modifier.weight(0.66f).fillMaxHeight())
        phone(Modifier.weight(0.34f).fillMaxHeight())
    }
}

// MARK: Mandos

private fun actionIcon(a: DockAction) = when (a.kind) {
    "mic" -> if (a.active == true) Ico.MIC_OFF else Ico.MIC
    "mute" -> if (a.active == true) Ico.MUTE else Ico.VOLUME
    "lock" -> Ico.LOCK
    "shortcut" -> Ico.SHORTCUT
    else -> Ico.APP
}

private fun actionSubtitle(a: DockAction) = when (a.kind) {
    "mic" -> if (a.active == true) tr("Silenciado") else tr("Activo")
    "mute" -> if (a.active == true) tr("Silenciado") else tr("Con sonido")
    "lock" -> "⌃⌘Q"
    "shortcut" -> tr("Atajo")
    else -> tr("Abrir app")
}

@Composable
fun ControlsPage(ui: Ui) {
    val main: @Composable (Modifier) -> Unit = { mod ->
        Column(mod, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            ContextStrip(ui)
            Box(Modifier.weight(1f).fillMaxWidth()) { ActionGrid(ui) }
        }
    }
    if (isPortrait()) Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        main(Modifier.fillMaxWidth().weight(1f))
        PowerPanel(ui, Modifier.fillMaxWidth().height(184.dp))
    } else Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        main(Modifier.weight(0.74f).fillMaxHeight())
        PowerPanel(ui, Modifier.weight(0.26f).fillMaxHeight())
    }
}

@Composable
private fun PowerPanel(ui: Ui, modifier: Modifier) {
    val awake = ui.snap?.keepAwake == true
    val usable = !ui.stale && ui.snap != null
    val saving = ui.snap?.lowPower
    val keep: @Composable (Modifier) -> Unit = { m ->
        SecondaryButton(if (awake) tr("● Siempre despierto") else tr("Mantener despierto"), m, color = if (awake) C.green else C.text, compact = true) {
            if (usable) ui.send(ClientCommand("keepawake", level = if (awake) 0 else 1))
        }
    }
    val save: @Composable (Modifier) -> Unit = { m ->
        val on = saving == true
        SecondaryButton(if (on) tr("● Ahorro de batería") else tr("Ahorro de batería"), m, color = if (on) C.amber else C.text, compact = true) {
            if (usable) ui.send(ClientCommand("lowpower", level = if (on) 0 else 1))
        }
    }
    // Sin lectura del ahorro de batería no se ofrece el botón.
    val toggles = if (saving == null) listOf(keep) else listOf(keep, save)
    val power: List<@Composable (Modifier) -> Unit> = listOf(
        { m -> HoldButton(tr("Suspender"), C.cyan, m, usable, 900) { ui.send(ClientCommand("power", op = "sleep")) } },
        { m -> HoldButton(tr("Reiniciar"), C.amber, m, usable, 1800) { ui.send(ClientCommand("power", op = "restart")) } },
        { m -> HoldButton(tr("Apagar"), C.red, m, usable, 1800) { ui.send(ClientCommand("power", op = "shutdown")) } },
    )
    Panel(modifier, pad = 10.dp) {
        Label(tr("Energía del Mac"), C.text)
        Column(Modifier.weight(1f).padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (isPortrait()) listOf(toggles, power).forEach { group ->
                Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    group.forEach { it(Modifier.weight(1f).fillMaxHeight()) }
                }
            } else (toggles + power).forEach { it(Modifier.fillMaxWidth().weight(1f)) }
        }
        Text(tr("Mantén pulsado para confirmar"), color = C.text3, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp), maxLines = 1)
    }
}

@Composable
private fun ActionGrid(ui: Ui) {
    val actions = ui.snap?.actions.orEmpty()
    var confirm by remember { mutableStateOf<DockAction?>(null) }
    if (actions.isEmpty()) {
        NoData(if (ui.snap?.actions == null) tr("Sin datos del Mac.") else tr("No hay botones.\nEn el Mac: menú NCI Dock › Mandos del dock."))
        return
    }
    fun run(a: DockAction) = ui.send(ClientCommand("action", actionId = a.id))
    val columns = if (actions.size <= 4) 2 else if (actions.size <= 9 || isPortrait()) 3 else 4
    val rows = actions.chunked(columns)
    Column(Modifier.fillMaxSize().then(if (rows.size > 3) Modifier.verticalScroll(rememberScrollState()) else Modifier).alpha(if (ui.stale) 0.5f else 1f),
        verticalArrangement = Arrangement.spacedBy(8.dp)) {
        rows.forEach { row ->
            Row(Modifier.fillMaxWidth().then(if (rows.size > 3) Modifier.height(92.dp) else Modifier.weight(1f)), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { a ->
                    val on = a.active == true
                    Panel(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(22.dp))
                        .clickable(enabled = !ui.stale) { if (a.kind == "lock" || a.kind == "shortcut") confirm = a else run(a) },
                        accent = if (on) C.amber else null, pad = 10.dp) {
                        Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Icon(actionIcon(a), if (on) C.amber else C.cyan, 30.dp)
                            Text(a.title, color = C.text, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, maxLines = if (isPortrait()) 2 else 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 7.dp))
                            Text(actionSubtitle(a), color = if (on) C.amber else C.text3, fontSize = 11.sp, maxLines = 1)
                        }
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
        if (rows.size == 1) Spacer(Modifier.weight(1f))
    }
    confirm?.let { a ->
        DockDialog(onDismissRequest = { confirm = null }, containerColor = C.surface,
            title = { Text(if (a.kind == "lock") tr("¿Bloquear el Mac?") else tr("¿Ejecutar «{0}»?", a.title), color = C.text) },
            text = { Text(if (a.kind == "lock") tr("Tendrás que desbloquearlo en el Mac.") else tr("El atajo se ejecutará en tu Mac."), color = C.text2) },
            confirmButton = { DialogButton({ confirm = null; run(a) }, Modifier.heightIn(min = 48.dp)) { Text(tr("Sí"), color = C.cyan, fontSize = 17.sp) } },
            dismissButton = { DialogButton({ confirm = null }, Modifier.heightIn(min = 48.dp)) { Text(tr("Cancelar"), color = C.text2, fontSize = 17.sp) } })
    }
}

// MARK: Enfoque

@Composable
fun FocusPage(ui: Ui) {
    val t = activeTimer(ui.snap?.timers.orEmpty())
    val tick = secondTick(t?.state == "running")
    val today = ui.snap?.stats?.lastOrNull()
    val portrait = isPortrait()
    val clock: @Composable (Modifier) -> Unit = { mod ->
        Panel(mod, accent = if (t?.state == "finished") C.amber else null, pad = 14.dp) {
            val dial: @Composable () -> Unit = {
                val left = t?.let { remaining(it, tick, ui.conn.clockOffsetSec) } ?: 0.0
                Ring(if (t == null) 0f else (left / t.durationSec).toFloat(), if (t?.phase == "break") C.green else C.cyan, if (portrait) 180.dp else 224.dp, 12.dp) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(when { t == null -> "00:00"; t.state == "finished" -> tr("¡Tiempo!"); else -> fmt(left) },
                            color = if (t?.state == "finished") C.amber else if (t == null) C.text3 else C.text,
                            fontSize = if (t?.state == "finished") 36.sp else if (left >= 3600) 40.sp else 54.sp, fontWeight = FontWeight.ExtraLight, style = Tabular, maxLines = 1)
                        Text(t?.let { timerTitle(it) } ?: tr("Sin temporizador"), color = C.text2, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    }
                }
            }
            val controls: @Composable (Modifier) -> Unit = { m ->
                Column(m, verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (t != null && t.state != "finished") {
                        PrimaryButton(if (t.state == "running") tr("Pausar") else tr("Seguir"), Modifier.fillMaxWidth()) {
                            ui.send(ClientCommand("timer", timerAction = if (t.state == "running") "pause" else "resume", timerId = t.id))
                        }
                        SecondaryButton(tr("Cancelar"), Modifier.fillMaxWidth(), color = C.red) { ui.send(ClientCommand("timer", timerAction = "cancel", timerId = t.id)) }
                        Text(tr("Avisa en: ") + when (t.alertOn) { "mac" -> "Mac"; "both" -> tr("ambos"); else -> "dock" }, color = C.text3, fontSize = 12.sp)
                    } else {
                        Text(tr("Elige una duración o un ciclo Pomodoro."), color = C.text2, fontSize = 13.sp)
                        Text(tr("También con Siri en el Mac: «Iniciar enfoque de 25 minutos»."), color = C.text3, fontSize = 12.sp)
                    }
                }
            }
            if (portrait) Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.SpaceEvenly) {
                dial(); controls(Modifier.fillMaxWidth())
            } else Row(Modifier.fillMaxSize(), verticalAlignment = Alignment.CenterVertically) {
                dial(); controls(Modifier.weight(1f).padding(start = 14.dp))
            }
        }
    }
    val starters: @Composable (Modifier) -> Unit = { mod ->
            Panel(mod) {
                Label(tr("Iniciar (minutos)"))
                Spacer(Modifier.weight(1f))
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(5, 15, 25, 50).forEach { m -> SecondaryButton("$m", Modifier.weight(1f), compact = true) { startTimer(ui, m) } }
                }
                Spacer(Modifier.height(8.dp))
                PrimaryButton(tr("Pomodoro 4 × 25"), Modifier.fillMaxWidth(), color = C.cyan) {
                    ui.send(ClientCommand("timer", timerAction = "pomodoro", alertOn = ui.settings.timerAlertOn))
                }
                Spacer(Modifier.weight(1f))
                if (t?.cycle != null) Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
                    repeat(t.cycles ?: 4) { i -> Dot(if (i < (t.cycle ?: 0) - (if (t.phase == "focus") 1 else 0)) C.cyan else if (i == (t.cycle ?: 0) - 1) C.cyan.copy(alpha = 0.5f) else C.surface2, 10.dp) }
                    Text(if (t.phase == "break") tr("Descanso") else tr("Concentración"), color = C.text3, fontSize = 11.sp)
                } else Text(tr("25 de enfoque, 5 de descanso y 15 al final."), color = C.text3, fontSize = 11.sp, maxLines = 1)
            }
    }
    val done: @Composable (Modifier) -> Unit = { mod ->
            Panel(mod) {
                Label(tr("Enfoque completado hoy"))
                Spacer(Modifier.weight(1f))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    SmallStat(duration((today?.focusMinutes ?: 0.0) * 60), tr("tiempo"), C.cyan)
                    SmallStat("${today?.focusSessions ?: 0}", tr("bloques"))
                    SmallStat(duration(ui.snap?.stats.orEmpty().sumOf { it.focusMinutes } * 60), tr("7 días"))
                }
            }
    }
    if (portrait) Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        clock(Modifier.fillMaxWidth().height(348.dp))
        starters(Modifier.fillMaxWidth().height(160.dp))
        done(Modifier.fillMaxWidth().height(100.dp))
    } else Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        clock(Modifier.weight(0.58f).fillMaxHeight())
        Column(Modifier.weight(0.42f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            starters(Modifier.fillMaxWidth().weight(0.64f))
            done(Modifier.fillMaxWidth().weight(0.36f))
        }
    }
}
