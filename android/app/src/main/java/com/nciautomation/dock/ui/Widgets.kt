package com.nciautomation.dock.ui

import androidx.compose.ui.text.style.TextAlign
import com.nciautomation.dock.data.trMark
import com.nciautomation.dock.data.tr
import com.nciautomation.dock.data.I18n
import android.content.Context
import android.media.AudioManager
import android.view.KeyEvent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nciautomation.dock.DockApp
import com.nciautomation.dock.data.DockSettings
import com.nciautomation.dock.data.Weather
import com.nciautomation.dock.data.WeatherRepository
import com.nciautomation.dock.net.ClientCommand
import com.nciautomation.dock.net.DockTimer
import com.nciautomation.dock.notif.NotifStore
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date

fun fmt(sec: Double): String {
    val s = sec.toLong(); val h = s / 3600; val m = (s % 3600) / 60; val r = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, r) else "%02d:%02d".format(m, r)
}

fun duration(sec: Double): String {
    val m = (sec / 60).toLong()
    return if (m >= 60) "${m / 60} h ${m % 60} min" else "$m min"
}

fun rate(bps: Double): Pair<String, String> = when {
    bps >= 1_000_000 -> "%.1f".format(bps / 1_000_000) to "MB/s"
    bps >= 1_000 -> "%.0f".format(bps / 1_000) to "KB/s"
    else -> "%.0f".format(bps) to "B/s"
}

/** Reloj que cambia solo al cambiar el minuto. */
@Composable
fun minuteTick(): Long {
    var tick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(60_000L - System.currentTimeMillis() % 60_000L + 50); tick = System.currentTimeMillis() } }
    return tick
}

/** Tic de 1 s solo mientras `active`. */
@Composable
fun secondTick(active: Boolean): Long {
    var tick by remember { mutableLongStateOf(System.currentTimeMillis()) }
    if (active) LaunchedEffect(Unit) { while (true) { tick = System.currentTimeMillis(); delay(1000L - System.currentTimeMillis() % 1000L) } }
    return tick
}

fun clockText(ms: Long): String = SimpleDateFormat("h:mm", I18n.locale).format(Date(ms))
fun amPmText(ms: Long): String = SimpleDateFormat("a", I18n.locale).format(Date(ms))
fun dateText(ms: Long, long: Boolean): String = SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(I18n.locale, if (long) "EEEEdMMMM" else "EEEdMMMM"), I18n.locale).format(Date(ms))
    .replaceFirstChar { it.uppercase() }

@Composable
fun HomeWidget(id: String, ui: Ui, modifier: Modifier, goTo: (String) -> Unit) {
    when (id) {
        "limites" -> UsageWidget(ui, modifier)
        "reloj" -> ClockWidget(ui, modifier)
        "mac" -> MacWidget(ui, modifier.clickable { goTo("sistema") })
        "reproductor" -> PlayerWidget(ui, modifier)
        "temporizador" -> TimerWidget(ui, modifier)
        "reunion" -> AgendaWidget(ui, modifier)
        "avisos" -> NotifWidget(ui, modifier, 2)
        "hoy" -> TodayWidget(ui, modifier.clickable { goTo("agentes") })
        "red" -> NetWidget(ui, modifier.clickable { goTo("sistema") })
        else -> Panel(modifier) { Label(tr("Widget desconocido")) }
    }
}

@Composable
fun ClockWidget(ui: Ui, modifier: Modifier) {
    val weather by ui.app.weather.weather.collectAsState()
    val tick = minuteTick()
    Panel(modifier, pad = 12.dp) {
        Row {
            Text(clockText(tick), color = C.text, fontSize = 42.sp, fontWeight = FontWeight.ExtraLight, style = Tabular, lineHeight = 43.sp, letterSpacing = (-1.2).sp, modifier = Modifier.alignByBaseline())
            Text(" " + amPmText(tick), color = C.text2, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.alignByBaseline())
        }
        Text(dateText(tick, false), color = C.text2, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Spacer(Modifier.weight(1f))
        if (ui.settings.weatherEnabled && ui.settings.city.isBlank()) {
            // Sin ciudad todavía: en vez de un error, una invitación que lleva a «Primeros pasos».
            Text(tr("Elige tu ciudad ›"), color = C.cyan, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                modifier = Modifier.clickable { ui.act.go(Screen.Setup) }.padding(vertical = 8.dp))
        } else if (ui.settings.weatherEnabled) WeatherLine(weather)
    }
}

@Composable
fun WeatherLine(w: Weather?) {
    if (w == null) return
    if (w.tempC.isNaN()) { Text(listOf(w.city, w.error).filter { !it.isNullOrBlank() }.joinToString(" · "), color = C.text3, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis); return }
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(Modifier.size(18.dp).background(Brush.linearGradient(if (w.isDay) listOf(Color(0xFFFFE9A8), Color(0xFFFF9F5A)) else listOf(Color(0xFFDCE4FF), Color(0xFF6F7BC4))), CircleShape))
        Spacer(Modifier.width(7.dp))
        Text("${w.tempC.toInt()}°", color = C.text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
        Spacer(Modifier.width(6.dp))
        Text(WeatherRepository.describe(w.code), color = C.text2, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    Text("${w.city} · ${hm(w.fetchedAt)}" + (w.error?.let { " · $it" } ?: ""), color = C.text3, fontSize = 10.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
fun SmallStat(value: String, label: String, color: Color = C.text) {
    Column {
        Text(value, color = color, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, style = Tabular, maxLines = 1)
        Text(label, color = C.text3, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

@Composable
fun MacWidget(ui: Ui, modifier: Modifier) {
    val m = ui.snap?.metrics
    val sys = ui.snap?.system
    Panel(modifier, pad = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label("MacBook", C.text2); Spacer(Modifier.weight(1f))
            if (m != null) Text(if (ui.stale) tr("lectura {0}", hm((m.readAt * 1000).toLong())) else "● " + ago(m.readAt, ui.conn.clockOffsetSec),
                color = if (ui.stale) C.amber else C.green, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
        if (m == null) { Text(tr("Sin datos del Mac"), color = C.text3, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp)); return@Panel }
        Column(Modifier.weight(1f).alpha(if (ui.stale) 0.5f else 1f)) {
            Row(Modifier.weight(1f).fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.width(62.dp)) {
                    Text("${m.cpuPercent.toInt()}%", color = if (m.cpuPercent >= 85) C.amber else C.text, fontSize = 25.sp, fontWeight = FontWeight.ExtraBold, style = Tabular, maxLines = 1)
                    Text("CPU", color = C.text3, fontSize = 11.sp, fontWeight = FontWeight.SemiBold)
                }
                Sparkline(sys?.cpuHistory.orEmpty(), C.cyan, Modifier.weight(1f).height(34.dp), max = 100.0)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                SmallStat("${m.memoryUsedPercent.toInt()}%", tr("Memoria"), when (m.memoryPressure) { "critical" -> C.red; "warning" -> C.amber; else -> C.text })
                SmallStat(m.batteryPercent?.let { "$it%" } ?: "—", if (m.charging != true) tr("Batería") else if (isPortrait()) tr("Batería") + " ⚡" else tr("Cargando ⚡"),
                    if ((m.batteryPercent ?: 100) <= 15 && m.onAC != true) C.amber else C.text)
                // En vertical la tarjeta es estrecha: la red se ve en la página Sistema y en el widget «Red en vivo».
                if (!isPortrait()) {
                    val down = rate(sys?.netDownBps ?: 0.0)
                    SmallStat(if (sys == null) "—" else "↓${down.first}", if (sys == null) tr("Red") else down.second)
                }
            }
        }
    }
}

@Composable
fun NetWidget(ui: Ui, modifier: Modifier) {
    val sys = ui.snap?.system
    Panel(modifier, pad = 12.dp) {
        Label(tr("Red en vivo"))
        if (sys == null) { Text(tr("Sin datos del Mac"), color = C.text3, fontSize = 14.sp); return@Panel }
        val d = rate(sys.netDownBps); val u = rate(sys.netUpBps)
        Sparkline(sys.netHistory, C.cyan, Modifier.weight(1f).fillMaxWidth().padding(vertical = 8.dp).alpha(if (ui.stale) 0.5f else 1f))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            SmallStat("↓ ${d.first}", d.second); SmallStat("↑ ${u.first}", u.second)
        }
    }
}

/** Botones «Saltar…» que el Mac encontró en el video que suena. Solo se pulsan al tocarlos aquí. */
@Composable
fun SkipButtons(ui: Ui, modifier: Modifier = Modifier, max: Int = 2) {
    val list = ui.snap?.skips.orEmpty()
    if (list.isEmpty() || ui.stale) return
    val narrow = isPortrait()
    Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        list.take(max).forEach { sk ->
            PrimaryButton(tr(sk.label) + if (narrow && max == 1) "" else " ▸▸", Modifier.weight(1f), color = C.amber) { ui.send(ClientCommand("skip", op = sk.kind)) }
        }
    }
}

/** Pausa si hay algo sonando, reproducir si está en pausa; combinado cuando no se sabe. */
fun playIcon(ui: Ui) = ui.snap?.nowPlaying?.let { if (it.playing) Ico.PAUSE else Ico.PLAY } ?: Ico.PLAYPAUSE

/** Teclas del teléfono: controla lo que suene en este teléfono. No requiere permisos. */
object PhoneMedia {
    fun key(ctx: Context, code: Int) {
        val am = ctx.getSystemService(AudioManager::class.java)
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, code))
        am.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, code))
    }
    fun volume(ctx: Context, up: Boolean) {
        ctx.getSystemService(AudioManager::class.java).adjustStreamVolume(AudioManager.STREAM_MUSIC,
            if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
    }
}

@Composable
fun PlayerWidget(ui: Ui, modifier: Modifier) {
    val media = ui.snap?.media
    val allowed = ui.snap?.controls?.mediaKeysAllowed == true
    // En vertical cada widget ocupa media pantalla: menos margen para que quepan los tres botones.
    Panel(modifier, pad = if (isPortrait()) 8.dp else 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(40.dp).clip(RoundedCornerShape(12.dp)).background(Brush.linearGradient(listOf(C.cyan, Color(0xFF6B4BD8)))), contentAlignment = Alignment.Center) {
                Icon(Ico.MEDIA, Color.White, 22.dp)
            }
            Spacer(Modifier.width(9.dp))
            Column(Modifier.weight(1f)) {
                val np = ui.snap?.nowPlaying
                Text(media?.title ?: np?.title ?: np?.app ?: tr("Audio del Mac"), color = C.text, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(when {
                    !allowed && ui.snap != null -> tr("Actívalas en el Mac")
                    media != null -> "${media.artist} · ${media.source}"
                    np != null -> (if (np.playing) tr("▶ Sonando") else tr("❚❚ En pausa")) + " · ${np.app}"
                    else -> tr("Nada sonando")
                }, color = if (!allowed && ui.snap != null) C.amber else C.text3, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.weight(1f))
        // Con un «Saltar» disponible, el botón ocupa el sitio de los controles para tocarlo sin mirar dos veces.
        if (!ui.snap?.skips.isNullOrEmpty() && !ui.stale) SkipButtons(ui, max = 1)
        else Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly, verticalAlignment = Alignment.CenterVertically) {
            val on = allowed && !ui.stale
            RoundIconButton(Ico.PREV, 48.dp, false, on) { ui.send(ClientCommand("mediakey", key = "prev")) }
            RoundIconButton(playIcon(ui), 52.dp, true, on) { ui.send(ClientCommand("mediakey", key = "playpause")) }
            RoundIconButton(Ico.NEXT, 48.dp, false, on) { ui.send(ClientCommand("mediakey", key = "next")) }
        }
    }
}

fun activeTimer(timers: List<DockTimer>) = timers.lastOrNull { it.state == "running" || it.state == "paused" } ?: timers.lastOrNull { it.state == "finished" }

fun remaining(t: DockTimer, tick: Long, offset: Double): Double = when (t.state) {
    "running" -> ((t.endsAt ?: 0.0) - (tick / 1000.0 + offset)).coerceAtLeast(0.0)
    "paused" -> t.remainingSec
    else -> 0.0
}

/** El Mac cuenta como concentración los temporizadores llamados así: se envía tal cual y se traduce al mostrarlo. */
private val FOCUS_LABEL = trMark("Enfoque")
private val BREAK_LABEL = trMark("Descanso")

fun timerTitle(t: DockTimer): String = tr(t.label) + (if (t.cycle != null) " ${t.cycle}/${t.cycles}" else "") + (if (t.origin == "siri") " · Siri" else "")

fun startTimer(ui: Ui, minutes: Int) = ui.send(ClientCommand("timer", timerAction = "start", minutes = minutes.toDouble(),
    label = if (minutes == 25) FOCUS_LABEL else "$minutes min", alertOn = ui.settings.timerAlertOn))

@Composable
fun TimerWidget(ui: Ui, modifier: Modifier) {
    val t = activeTimer(ui.snap?.timers.orEmpty())
    val tick = secondTick(t?.state == "running")
    Panel(modifier, accent = if (t?.state == "finished") C.amber else null, pad = 12.dp) {
        if (t == null) {
            Label(tr("Temporizador"))
            Spacer(Modifier.weight(1f))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(5, 25, 50).forEach { m -> SecondaryButton("$m", Modifier.weight(1f), compact = true) { startTimer(ui, m) } }
            }
            Text(tr("Minutos · o pídelo a Siri en el Mac"), color = C.text3, fontSize = 10.sp, modifier = Modifier.padding(top = 4.dp), maxLines = 1)
            return@Panel
        }
        val left = remaining(t, tick, ui.conn.clockOffsetSec)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Ring((left / t.durationSec).toFloat(), C.cyan, 40.dp, 5.dp)
            Spacer(Modifier.width(9.dp))
            Column {
                Text(if (t.state == "finished") tr("¡Tiempo!") else fmt(left), color = if (t.state == "finished") C.amber else C.text,
                    fontSize = 28.sp, fontWeight = FontWeight.Light, style = Tabular, lineHeight = 30.sp, maxLines = 1)
                Text(timerTitle(t), color = C.text3, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        Spacer(Modifier.weight(1f))
        if (t.state != "finished") Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            SecondaryButton(if (t.state == "running") tr("Pausar") else tr("Seguir"), Modifier.weight(1f), compact = true) {
                ui.send(ClientCommand("timer", timerAction = if (t.state == "running") "pause" else "resume", timerId = t.id))
            }
            SecondaryButton(tr("Cancelar"), Modifier.weight(1f), color = C.red, compact = true) { ui.send(ClientCommand("timer", timerAction = "cancel", timerId = t.id)) }
        }
    }
}

@Composable
fun AgendaWidget(ui: Ui, modifier: Modifier) {
    val a = ui.snap?.agenda
    val tick = minuteTick()
    var reveal by remember { mutableStateOf(false) }
    Panel(modifier.clickable { reveal = !reveal }, pad = 12.dp) {
        Label(tr("Próxima reunión"))
        Spacer(Modifier.weight(1f))
        val ev = a?.next
        when {
            a == null || a.status == "off" -> Text(tr("Actívala en el menú de NCI Dock del Mac."), color = C.text3, fontSize = 13.sp)
            a.status == "denied" -> Text(tr("Falta el permiso de Calendario en el Mac."), color = C.amber, fontSize = 13.sp)
            ev == null -> Text(tr("Nada en las próximas 36 horas."), color = C.text2, fontSize = 14.sp)
            else -> {
                val mins = ((ev.start - (tick / 1000.0 + ui.conn.clockOffsetSec)) / 60).toInt()
                Text(when { mins < 0 -> tr("En curso"); mins == 0 -> tr("Ahora"); mins < 60 -> tr("En {0} min", mins); else -> hm((ev.start * 1000).toLong()).let { if (it.startsWith("1:")) tr("A la {0}", it) else tr("A las {0}", it) } },
                    color = if (mins in 0..10) C.amber else C.text, fontSize = 24.sp, fontWeight = FontWeight.Light, maxLines = 1)
                val show = ui.settings.showEventTitle || reveal
                Text(if (show) ev.title else tr("Título oculto · toca para ver"), color = if (show) C.text2 else C.text3, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (joinableNow(ev, tick / 1000.0 + ui.conn.clockOffsetSec) && !ui.stale) Text(tr("Unirse en el Mac ›"), color = C.cyan, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.clickable { ui.send(ClientCommand("join")) }.padding(vertical = 6.dp))
            }
        }
        Spacer(Modifier.weight(1f))
    }
}

@Composable
fun TodayWidget(ui: Ui, modifier: Modifier) {
    val d = ui.snap?.stats?.lastOrNull()
    Panel(modifier, pad = 12.dp) {
        Label(tr("Agentes hoy"))
        Spacer(Modifier.weight(1f))
        if (d == null) Text(tr("Sin datos todavía."), color = C.text3, fontSize = 13.sp)
        else {
            Text(duration(d.projects.sumOf { it.workingSec }), color = C.text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1)
            Text(tr("trabajando"), color = C.text3, fontSize = 11.sp)
            Spacer(Modifier.weight(1f))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                SmallStat(duration(d.projects.sumOf { it.waitingSec }), tr("esperándote"), C.amber)
                SmallStat("${d.approved}/${d.denied}", tr("aprob./rech."))
            }
        }
    }
}

@Composable
fun NotifWidget(ui: Ui, modifier: Modifier, count: Int) {
    val ctx = LocalContext.current
    val items by NotifStore.items.collectAsState()
    Panel(modifier, pad = 12.dp) {
        Row { Label(tr("Avisos")); Spacer(Modifier.weight(1f)); if (items.isNotEmpty()) Text("${items.size}", color = C.text3, fontSize = 12.sp) }
        val blocked = when {
            !NotifStore.available -> tr("Esta variante no lee los avisos del teléfono.")
            NotifStore.blockedByLowRam(ctx) -> tr("Android no permite leer avisos en este equipo.")
            !NotifStore.permissionGranted(ctx) -> tr("Sin permiso de acceso a notificaciones (Ajustes).")
            ui.settings.notifApps.isEmpty() -> tr("Elige qué apps mostrar en Ajustes.")
            items.isEmpty() -> tr("Sin avisos nuevos.")
            else -> null
        }
        if (blocked != null) { Text(blocked, color = C.text3, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)); return@Panel }
        items.take(count).forEach { n ->
            Column(Modifier.fillMaxWidth().padding(top = 5.dp).clip(RoundedCornerShape(11.dp)).background(C.surface2)
                .clickable { try { n.contentIntent?.send() } catch (_: Exception) {} }.padding(horizontal = 9.dp, vertical = 5.dp)) {
                val hidden = !ui.settings.showNotifContent || n.isPrivate
                Text(n.appLabel + if (n.count > 1) " · ${n.count}" else "", color = C.text3, fontSize = 11.sp, maxLines = 1)
                Text(if (hidden) tr("Nuevo aviso") else n.title, color = C.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** Modo ambiente: reloj grande y atenuado. Se desplaza un poco cada minuto para no fijar la imagen. */
@Composable
fun AmbientScreen(app: DockApp, settings: DockSettings) {
    val tick = minuteTick()
    val snap by app.repo.snapshot.collectAsState()
    val conn by app.repo.conn.collectAsState()
    val weather by app.weather.weather.collectAsState()
    val step = ((tick / 60_000) % 8).toInt()
    val dx: Dp = listOf(0, 10, 18, 10, 0, -10, -18, -10)[step].dp
    val dy: Dp = listOf(-8, -5, 0, 5, 8, 5, 0, -5)[step].dp
    val portrait = isPortrait()
    Box(Modifier.fillMaxSize().background(Color.Black), contentAlignment = Alignment.Center) {
        Column(Modifier.offset(dx, dy).padding(horizontal = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Row {
                Text(clockText(tick), color = C.text, fontSize = if (portrait) 92.sp else 128.sp, fontWeight = FontWeight.ExtraLight, style = Tabular, lineHeight = if (portrait) 96.sp else 132.sp, letterSpacing = (-4).sp, modifier = Modifier.alignByBaseline())
                Text(" " + amPmText(tick), color = C.text2, fontSize = 28.sp, fontWeight = FontWeight.Light, maxLines = 1, modifier = Modifier.alignByBaseline())
            }
            val w = weather
            Text(dateText(tick, true) + (if (settings.weatherEnabled && w != null && !w.tempC.isNaN()) "  ·  ${w.tempC.toInt()}°" else ""),
                color = C.text2, fontSize = if (portrait) 16.sp else 18.sp, fontWeight = FontWeight.Medium, textAlign = TextAlign.Center)
            Spacer(Modifier.height(16.dp))
            val parts = buildList {
                val working = snap?.agents?.count { it.state == "working" } ?: 0
                add(if (conn.link != com.nciautomation.dock.data.Link.CONNECTED) tr("Sin conexión con el Mac") else if (working == 0) tr("Agentes en calma") else if (working == 1) tr("1 agente trabajando") else tr("{0} agentes trabajando", working))
                snap?.timers?.lastOrNull { it.state == "running" }?.let { t -> t.endsAt?.let { add(tr("{0} termina {1}", tr(t.label), hm(((it - conn.clockOffsetSec) * 1000).toLong()))) } }
                snap?.agenda?.next?.let { add(tr("Reunión {0}", hm((it.start * 1000).toLong()))) }
            }
            Text(parts.joinToString(if (portrait) "\n" else "   ·   "), color = C.cyan.copy(alpha = 0.85f), fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                maxLines = if (portrait) 4 else 1, textAlign = TextAlign.Center)
        }
    }
}
