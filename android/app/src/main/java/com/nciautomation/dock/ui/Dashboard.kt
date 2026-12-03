package com.nciautomation.dock.ui

import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.activity.compose.BackHandler
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.foundation.layout.RowScope
import com.nciautomation.dock.data.trMark
import com.nciautomation.dock.data.tr
import com.nciautomation.dock.data.I18n
import com.nciautomation.dock.R
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.Image
import android.content.Intent
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.lerp
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nciautomation.dock.DockApp
import com.nciautomation.dock.MainActivity
import com.nciautomation.dock.data.ConnState
import com.nciautomation.dock.data.DockSettings
import com.nciautomation.dock.data.Link
import com.nciautomation.dock.data.Weather
import com.nciautomation.dock.data.WeatherRepository
import com.nciautomation.dock.net.ClientCommand
import com.nciautomation.dock.net.DockSnapshot
import com.nciautomation.dock.net.PendingRequest
import com.nciautomation.dock.notif.DockNotif
import com.nciautomation.dock.notif.NotifStore
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

sealed class Screen {
    data object Dashboard : Screen()
    data object Settings : Screen()
    data object Pairing : Screen()
    data object Processes : Screen()
    data object Demo : Screen()
    data object Setup : Screen()
}

/** Contexto de las páginas del tablero. En demostración nada se envía al Mac. */
class Ui(
    val act: MainActivity, val app: DockApp, val snap: DockSnapshot?, val conn: ConnState, val settings: DockSettings, val demo: Boolean,
) {
    val stale get() = !demo && conn.link != Link.CONNECTED
    val pending get() = snap?.requests?.filter { it.status == "pending" }.orEmpty()
    fun send(c: ClientCommand) {
        if (demo) app.repo.showToast(tr("Demostración: no se envió nada"), true) else app.repo.send(c)
    }
}

data class PageInfo(val title: String, val icon: String)

val PAGE_INFO = mapOf(
    "inicio" to PageInfo(trMark("Inicio"), Ico.HOME), "agentes" to PageInfo(trMark("Agentes"), Ico.AGENTS),
    "apps" to PageInfo(trMark("Apps"), Ico.APP), "control" to PageInfo(trMark("Control"), Ico.POINTER), "avisos" to PageInfo(trMark("Avisos"), Ico.BELL), "sistema" to PageInfo(trMark("Sistema"), Ico.SYSTEM),
    "reproductor" to PageInfo(trMark("Música"), Ico.MEDIA), "mandos" to PageInfo(trMark("Mandos"), Ico.CONTROLS), "enfoque" to PageInfo(trMark("Enfoque"), Ico.FOCUS),
)

private fun nightNow(): Boolean = Calendar.getInstance().get(Calendar.HOUR_OF_DAY).let { it >= 20 || it < 7 }

@Composable
fun DockRoot(act: MainActivity, app: DockApp) {
    val settings by app.settings.state.collectAsState()
    var night by remember { mutableStateOf(nightNow()) }
    LaunchedEffect(Unit) { while (true) { delay(60_000); night = nightNow() } }
    val palette = if (settings.nightAuto && night) Palettes.night else Palettes.byId(settings.theme)
    if (activePalette != palette) activePalette = palette
    // Entrada animada: una vez por arranque (no al girar la pantalla) y nunca con las animaciones del sistema apagadas.
    val ctx = LocalContext.current
    var introDone by rememberSaveable { mutableStateOf(!motionEnabled(ctx)) }
    val intro = remember { Animatable(if (introDone) 1f else 0f) }
    LaunchedEffect(Unit) { if (!introDone) { intro.animateTo(1f, tween(INTRO_MS, easing = LinearEasing)); introDone = true } }
    DockTheme {
        Box(Modifier.fillMaxSize().aurora()) {
            Box(if (introDone) Modifier.fillMaxSize() else Modifier.fillMaxSize().graphicsLayer {
                val r = introReveal(intro.value)
                alpha = r; scaleX = 0.965f + 0.035f * r; scaleY = scaleX; translationY = (1f - r) * 14.dp.toPx()
            }) {
            when (act.screen) {
                Screen.Dashboard -> {
                    val snap by app.repo.snapshot.collectAsState()
                    val conn by app.repo.conn.collectAsState()
                    DockShell(Ui(act, app, snap, conn, settings, demo = false))
                }
                Screen.Demo -> {
                    val demo = remember { DemoData.snapshot() }
                    DockShell(Ui(act, app, demo, ConnState(Link.CONNECTED, "Demo", System.currentTimeMillis()), settings, demo = true))
                }
                Screen.Settings -> SettingsScreen(act, app)
                Screen.Pairing -> PairingScreen(act, app)
                Screen.Processes -> ProcessesScreen(act, app)
                Screen.Setup -> SetupScreen(act, app)
            }
            }
            if (act.screen != Screen.Pairing && settings.popup) {
                val live by app.repo.snapshot.collectAsState()
                val conn by app.repo.conn.collectAsState()
                val demoSnap = remember { DemoData.snapshot() }
                val isDemo = act.screen == Screen.Demo
                val ui = Ui(act, app, if (isDemo) demoSnap else live, if (isDemo) ConnState(Link.CONNECTED, "Demo", System.currentTimeMillis()) else conn, settings, isDemo)
                val open = ui.popupCandidates().filter { it.id !in act.popupDismissed }
                val shown = open.firstOrNull { it.id == act.popupSelected } ?: open.firstOrNull()
                LaunchedEffect(shown != null) { act.onDecisionVisible(shown != null) }
                if (shown != null && (!ui.stale)) {
                    // La solicitud mostrada se fija: otra nueva no la sustituye bajo el dedo.
                    LaunchedEffect(shown.id) { act.popupSelected = shown.id }
                    DecisionPopup(ui, shown) { act.popupDismissed = act.popupDismissed + shown.id; act.popupSelected = null }
                }
            }
            if (act.screen == Screen.Dashboard || act.screen == Screen.Demo) UpdatePrompt(act, app)
            act.pendingPair?.let { PairLinkDialog(act, app, it) }
            DialogHost()
            val toast by app.repo.toast.collectAsState()
            toast?.let { t ->
                var visible by remember(t.at) { mutableStateOf(true) }
                LaunchedEffect(t.at) { delay(4000); visible = false }
                if (visible && t.text.isNotBlank()) {
                    Text(
                        (if (t.ok) "✓ " else "⚠ ") + t.text, color = if (t.ok) C.onSolid else C.text, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.align(Alignment.TopCenter).padding(10.dp)
                            .glow(if (t.ok) C.cyan else C.red, 14.dp, spread = 8.dp, strength = 0.6f)
                            .background(if (t.ok) C.text else C.redDim, RoundedCornerShape(14.dp)).padding(horizontal = 18.dp, vertical = 11.dp),
                    )
                }
            }
            if (act.dimmed) {
                val dashboard = act.screen == Screen.Dashboard || act.screen == Screen.Demo
                if (settings.ambient && dashboard) AmbientScreen(app, settings)
                else Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.55f)))
            }
            if (!introDone) IntroOverlay(intro.value)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun DockShell(ui: Ui) {
    val pages = ui.settings.visiblePages
    val pager = rememberPagerState(initialPage = pages.indexOf(ui.act.page).coerceAtLeast(0)) { pages.size }
    val scope = rememberCoroutineScope()
    var selected by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(pager.currentPage, pages) { pages.getOrNull(pager.currentPage)?.let { ui.act.page = it } }
    // Una decisión nueva trae el tablero a Inicio (configurable). Solo cuando aparece una que no estaba.
    val seen = remember { mutableSetOf<String>() }
    LaunchedEffect(ui.pending.map { it.id }) {
        val fresh = ui.pending.any { seen.add(it.id) }
        if (fresh && ui.settings.jumpToDecision && !ui.demo) pager.animateScrollToPage(pages.indexOf("inicio").coerceAtLeast(0))
    }
    fun goTo(id: String) { val i = pages.indexOf(id); if (i >= 0) scope.launch { pager.animateScrollToPage(i) } }

    val portrait = isPortrait()
    var askPin by remember { mutableStateOf(false) }
    var allPages by remember { mutableStateOf(false) }
    LaunchedEffect(portrait) { if (!portrait) allPages = false } // al girar no queda la hoja pendiente
    val decide: () -> Unit = { goTo("inicio") }
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout).padding(top = if (portrait) 2.dp else 8.dp, bottom = 5.dp)) {
        // En vertical el estado y los ajustes van arriba; la barra de abajo queda solo para las páginas.
        if (portrait) Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            LinkStatus(ui, Modifier.weight(1f)) { askPin = true }
            NavActions(ui, decide)
        }
        if (ui.stale) ConnectionBanner(ui.conn, ui.app) else TrustWarning(ui)
        // En «Control» el deslizamiento pertenece al trackpad: se cambia de página con la barra.
        HorizontalPager(pager, Modifier.weight(1f).fillMaxWidth(), userScrollEnabled = pages.getOrNull(pager.currentPage) != "control") { i ->
            // Profundidad al cambiar de página: la que se va se aleja y se atenúa un poco.
            Box(Modifier.fillMaxSize().graphicsLayer {
                val off = kotlin.math.abs((pager.currentPage - i) + pager.currentPageOffsetFraction).coerceAtMost(1f)
                val s = 1f - 0.05f * off
                scaleX = s; scaleY = s; alpha = 1f - 0.45f * off
            }.padding(horizontal = 10.dp)) {
                when (pages.getOrNull(i)) {
                    "inicio" -> HomePage(ui, selected, onSelect = { selected = it }, goTo = ::goTo)
                    "agentes" -> AgentsPage(ui) { id -> ui.act.popupDismissed = ui.act.popupDismissed - id; ui.act.popupSelected = id; selected = id; goTo("inicio") }
                    "apps" -> AppsPage(ui)
                    "control" -> RemotePage(ui)
                    "avisos" -> NoticesPage(ui)
                    "sistema" -> SystemPage(ui)
                    "reproductor" -> PlayerPage(ui)
                    "mandos" -> ControlsPage(ui)
                    "enfoque" -> FocusPage(ui)
                }
            }
        }
        Spacer(Modifier.height(5.dp))
        val onPage: (Int) -> Unit = { scope.launch { pager.animateScrollToPage(it) } }
        if (portrait) NavDock(pages, pager.currentPage, onPage) { allPages = true }
        else NavBar(ui, pages, pager.currentPage, onPage, onDecision = decide) { askPin = true }
    }
    if (portrait && allPages) NavSheet(pages, pager.currentPage, onPage = { allPages = false; scope.launch { pager.scrollToPage(it) } }) { allPages = false }
    if (askPin) MaintenanceDialog(ui.act, ui.app) { askPin = false }
}

/** Logo y estado del enlace. Mantener el logo abre mantenimiento. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun LinkStatus(ui: Ui, modifier: Modifier, onMaintenance: () -> Unit) {
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        Image(painterResource(R.drawable.nci_symbol), contentDescription = "NCI Automation",
            modifier = Modifier.combinedClickable(onClick = {}, onLongClick = onMaintenance).padding(horizontal = 4.dp, vertical = 12.dp).height(24.dp).width(27.dp))
        Spacer(Modifier.width(8.dp))
        val (label, color) = if (ui.demo) tr("DEMOSTRACIÓN") to C.amber else when (ui.conn.link) {
            Link.CONNECTED -> tr("En línea") to C.green
            Link.CONNECTING -> tr("Conectando") to C.text2
            Link.MAC_SLEEPING -> tr("Mac en reposo") to C.text2
            Link.NO_WIFI -> tr("Sin Wi‑Fi") to C.amber
            Link.UNREACHABLE -> tr("Sin conexión") to C.amber
            Link.REVOKED -> tr("Revocado") to C.red
            Link.EXPIRED -> tr("Permiso vencido") to C.amber
            Link.UNPAIRED -> tr("Sin emparejar") to C.amber
        }
        Dot(color, 8.dp); Spacer(Modifier.width(5.dp))
        val via = when (ui.conn.via) { "usb" -> tr("Cable"); "wifi" -> "Wi‑Fi"; "bluetooth" -> "Bluetooth"; else -> "" }
        Text(if (!ui.demo && ui.conn.link == Link.CONNECTED && via.isNotEmpty()) via else label, color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

/** Decisiones pendientes y ajustes. */
@Composable
fun NavActions(ui: Ui, onDecision: () -> Unit) {
    val newer by ui.app.updates.state.collectAsState()
    if (newer.newer != null) StatusPill(tr("Nueva versión"), C.green, "↑", Modifier.clickable { ui.act.go(Screen.Settings) }.padding(vertical = 6.dp, horizontal = 2.dp))
    val n = ui.pending.size
    if (n > 0) StatusPill("$n", C.amber, "!", Modifier.clickable {
        ui.act.popupDismissed = emptySet(); onDecision()
    }.padding(vertical = 6.dp))
    Box(Modifier.size(48.dp).clip(CircleShape).clickable { ui.act.go(Screen.Settings) }, contentAlignment = Alignment.Center) {
        Icon(Ico.SETTINGS, C.text2, 22.dp)
    }
}

/** Barra inferior en horizontal: estado del enlace · páginas · decisiones y ajustes. */
@Composable
fun NavBar(ui: Ui, pages: List<String>, current: Int, onPage: (Int) -> Unit, onDecision: () -> Unit, onMaintenance: () -> Unit) {
    Row(Modifier.fillMaxWidth().height(48.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
        LinkStatus(ui, Modifier.weight(1f), onMaintenance)
        Row(
            Modifier.height(48.dp).background(Brush.verticalGradient(listOf(C.surface.copy(alpha = 0.92f), C.surface.copy(alpha = 0.78f))), RoundedCornerShape(24.dp))
                .border(1.dp, Brush.verticalGradient(listOf(Color(0x2EFFFFFF), Color(0x10FFFFFF))), RoundedCornerShape(24.dp)).specular(alpha = 0.4f)
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            pages.forEachIndexed { i, id ->
                val info = PAGE_INFO.getValue(id)
                NavPill(info.icon, tr(info.title), i == current) { onPage(i) }
            }
        }
        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.End, verticalAlignment = Alignment.CenterVertically) { NavActions(ui, onDecision) }
    }
}

/** Página de la barra horizontal. La elegida se ilumina con el acento y muestra su nombre con una transición corta. */
@Composable
private fun NavPill(icon: String, label: String, on: Boolean, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val k by animateFloatAsState(if (on) 1f else 0f, tween(240), label = "nav")
    val shape = RoundedCornerShape(20.dp)
    val hi = C.accentHi; val acc = C.cyan
    Row(
        Modifier.pressScale(src, 0.92f).height(40.dp)
            .drawBehind {
                if (k > 0.01f) {
                    val r = CornerRadius(20.dp.toPx())
                    // Halo y relleno del acento: aparecen con la selección.
                    for (g in 1..4) {
                        val grow = g * 2.2.dp.toPx()
                        drawRoundRect(acc.copy(alpha = 0.10f * k * (1f - g / 5f)), Offset(-grow, -grow), Size(size.width + grow * 2, size.height + grow * 2),
                            CornerRadius(r.x + grow), style = Stroke(2.6.dp.toPx()))
                    }
                    drawRoundRect(Brush.linearGradient(listOf(hi, acc)), cornerRadius = r, alpha = k)
                }
            }
            .clip(shape).clickable(src, LocalIndication.current, role = Role.Tab, onClick = onClick).semantics { selected = on }
            .padding(horizontal = 11.dp).animateContentSize(spring(dampingRatio = 0.8f, stiffness = 500f)),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(icon, lerp(C.text2, C.onSolid, k), 20.dp)
        if (on) { Spacer(Modifier.width(6.dp)); Text(label, color = C.onSolid, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, modifier = Modifier.alpha(k)) }
    }
}

/** Páginas que se ven siempre en la barra vertical: las primeras del orden elegido en Ajustes. */
private const val NAV_FIXED = 4

/**
 * Barra de páginas en vertical: una sola fila con las cuatro primeras y «Más» para el resto. Si la página
 * abierta es una de las demás, «Más» muestra su icono y su nombre para saber siempre dónde se está.
 */
@Composable
fun NavDock(pages: List<String>, current: Int, onPage: (Int) -> Unit, onMore: () -> Unit) {
    val overflow = pages.size > NAV_FIXED + 1
    val shown = if (overflow) NAV_FIXED else pages.size
    val shape = RoundedCornerShape(32.dp)
    Row(Modifier.fillMaxWidth().padding(horizontal = 10.dp).height(64.dp).background(C.surface.copy(alpha = 0.88f), shape)
        .border(1.dp, Brush.verticalGradient(listOf(Color(0x2EFFFFFF), Color(0x10FFFFFF))), shape).specular(alpha = 0.4f).padding(5.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        pages.take(shown).forEachIndexed { i, id ->
            val info = PAGE_INFO.getValue(id)
            NavSlot(info.icon, tr(info.title), i == current, Modifier.weight(1f)) { onPage(i) }
        }
        if (overflow) {
            val other = if (current >= shown) pages.getOrNull(current)?.let { PAGE_INFO.getValue(it) } else null
            NavSlot(other?.icon ?: Ico.MORE, other?.let { tr(it.title) } ?: tr("Más"), other != null, Modifier.weight(1f), onClick = onMore)
        }
    }
}

@Composable
private fun NavSlot(icon: String, label: String, on: Boolean, modifier: Modifier, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    Column(modifier.fillMaxHeight().pressScale(src, 0.94f).clip(RoundedCornerShape(27.dp))
        .background(if (on) Brush.linearGradient(listOf(C.accentHi, C.cyan)) else SolidColor(Color.Transparent))
        .clickable(src, LocalIndication.current, role = Role.Tab, onClick = onClick).semantics { selected = on },
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
        Icon(icon, if (on) C.onSolid else C.text2, 22.dp)
        Text(label, color = if (on) C.onSolid else C.text2, fontSize = 11.sp, fontWeight = if (on) FontWeight.ExtraBold else FontWeight.SemiBold,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
    }
}

/** Hoja con todas las páginas, que sale desde abajo al tocar «Más». */
@Composable
fun NavSheet(pages: List<String>, current: Int, onPage: (Int) -> Unit, onClose: () -> Unit) {
    BackHandler(onBack = onClose)
    Box(Modifier.fillMaxSize().background(Color(0x99000000))
        .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }, onClick = onClose),
        contentAlignment = Alignment.BottomCenter) {
        val shape = RoundedCornerShape(30.dp)
        Column(Modifier.fillMaxWidth().windowInsetsPadding(WindowInsets.displayCutout).padding(8.dp).clip(shape).background(C.surface)
            .border(1.dp, Brush.verticalGradient(listOf(Color(0x66FFFFFF), Color(0x1AFFFFFF))), shape)
            .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) {}
            .padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Box(Modifier.align(Alignment.CenterHorizontally).width(40.dp).height(4.dp).background(C.line, CircleShape))
            Text(tr("Todas las páginas"), color = C.text, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(start = 4.dp))
            pages.withIndex().chunked(3).forEach { row ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    row.forEach { (i, id) ->
                        val info = PAGE_INFO.getValue(id)
                        val on = i == current
                        Column(Modifier.weight(1f).height(84.dp).clip(RoundedCornerShape(20.dp)).background(if (on) C.cyan else C.surface2)
                            .clickable(role = Role.Tab) { onPage(i) }.semantics { selected = on },
                            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                            Icon(info.icon, if (on) C.onSolid else C.cyan, 28.dp)
                            Text(tr(info.title), color = if (on) C.onSolid else C.text, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 7.dp))
                        }
                    }
                    repeat(3 - row.size) { Spacer(Modifier.weight(1f)) }
                }
            }
            Text(tr("En la barra salen las cuatro primeras. Cambia el orden en Ajustes › Páginas del tablero."), color = C.text3,
                fontSize = 11.sp, textAlign = TextAlign.Center, modifier = Modifier.fillMaxWidth())
        }
    }
}

@Composable
fun ConnectionBanner(conn: ConnState, app: DockApp) {
    val (text, color) = when (conn.link) {
        Link.MAC_SLEEPING -> tr("El Mac está en reposo. Los datos son de la última lectura.") to C.text2
        Link.NO_WIFI -> tr("Sin Wi‑Fi en el teléfono. Funciones locales activas.") to C.amber
        Link.UNREACHABLE -> tr("No se alcanza el Mac ({0}). Solo se perdió la conexión.", conn.detail) to C.amber
        Link.REVOKED -> tr("Este dock fue revocado en el Mac. Empareja de nuevo en Ajustes.") to C.red
        Link.EXPIRED -> tr("El permiso de 5 días venció. En el Mac: «Autorizar 5 días…» con Touch ID o tu contraseña. El dock vuelve solo.") to C.amber
        Link.UNPAIRED -> tr("Empareja este teléfono con tu Mac en Ajustes.") to C.amber
        Link.CONNECTING -> tr("Conectando con el Mac…") to C.text2
        Link.CONNECTED -> "" to C.text
    }
    Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 6.dp).background(color.copy(alpha = 0.12f), RoundedCornerShape(14.dp))
        .padding(horizontal = 12.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(text, color = color, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).padding(vertical = 5.dp), maxLines = if (isPortrait()) 3 else 1, overflow = TextOverflow.Ellipsis)
        if (conn.lastSnapshotAt > 0 && !isPortrait()) Text(tr("Última: {0}", hm(conn.lastSnapshotAt)), color = C.text3, fontSize = 12.sp)
        if (conn.link == Link.UNREACHABLE || conn.link == Link.MAC_SLEEPING) {
            Text(tr("Reintentar"), color = C.cyan, fontSize = 13.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { app.repo.nudge() }.padding(start = 14.dp, top = 8.dp, bottom = 8.dp))
        }
    }
}

/** Aviso cuando queda menos de un día de permiso. El botón solo abre la ventana de autorización en el Mac. */
@Composable
fun TrustWarning(ui: Ui) {
    val until = ui.snap?.trustUntil ?: return
    val tick = minuteTick()
    val left = until - (tick / 1000.0 + ui.conn.clockOffsetSec)
    if (left > 86_400 || left <= 0) return
    val text = if (left >= 3600) "${(left / 3600).toInt()} h" else "${(left / 60).toInt().coerceAtLeast(1)} min"
    Row(Modifier.fillMaxWidth().padding(start = 10.dp, end = 10.dp, bottom = 6.dp).background(C.amberDim, RoundedCornerShape(14.dp)).padding(horizontal = 12.dp),
        verticalAlignment = Alignment.CenterVertically) {
        Text(tr("El permiso de este dock vence en {0}.", text), color = C.amber, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f).padding(vertical = 6.dp), maxLines = if (isPortrait()) 2 else 1)
        Text(tr("Renovar en el Mac"), color = C.cyan, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold,
            modifier = Modifier.clickable { ui.send(ClientCommand("renew")) }.padding(start = 14.dp, top = 10.dp, bottom = 10.dp))
    }
}

/** Hora en formato de 12 horas: «3:05 p. m.». */
fun hm(ms: Long): String = SimpleDateFormat("h:mm a", I18n.locale).format(Date(ms))

@Composable
fun HomePage(ui: Ui, selected: String?, onSelect: (String) -> Unit, goTo: (String) -> Unit) {
    val focus = ui.pending.firstOrNull { it.id == selected } ?: ui.pending.firstOrNull()
    val slots = ui.settings.homeSlots
    val center: @Composable (Modifier) -> Unit = { m ->
        Box(m) {
            if (focus != null) DecisionPanel(focus, ui.pending, ui.conn, ui.app, onSelect = onSelect, demo = ui.demo,
                onAnswer = { ui.act.popupDismissed = ui.act.popupDismissed - focus.id; ui.act.popupSelected = focus.id },
                allowBypass = ui.snap?.allowBypass == true)
            else AgentsPanel(ui, Modifier.fillMaxSize())
        }
    }
    if (isPortrait()) {
        // Dos widgets arriba, los agentes en el centro y otros dos abajo.
        val side = (LocalConfiguration.current.screenHeightDp * 0.205f).coerceIn(136f, 176f).dp
        val pair: @Composable (Int, Int) -> Unit = { a, b ->
            Row(Modifier.fillMaxWidth().height(side), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                HomeWidget(slots[a], ui, Modifier.weight(1f).fillMaxHeight(), goTo)
                HomeWidget(slots[b], ui, Modifier.weight(1f).fillMaxHeight(), goTo)
            }
        }
        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            pair(0, 1)
            center(Modifier.weight(1f).fillMaxWidth())
            pair(2, 3)
        }
    } else Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Column(Modifier.weight(0.27f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            HomeWidget(slots[0], ui, Modifier.weight(0.47f).fillMaxWidth(), goTo)
            HomeWidget(slots[1], ui, Modifier.weight(0.53f).fillMaxWidth(), goTo)
        }
        center(Modifier.weight(0.45f).fillMaxHeight())
        Column(Modifier.weight(0.28f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            HomeWidget(slots[2], ui, Modifier.weight(0.53f).fillMaxWidth(), goTo)
            HomeWidget(slots[3], ui, Modifier.weight(0.47f).fillMaxWidth(), goTo)
        }
    }
}

@Composable
fun AgentsPanel(ui: Ui, modifier: Modifier, onPick: ((String) -> Unit)? = null) {
    var sessionFor by remember { mutableStateOf<com.nciautomation.dock.net.AgentSession?>(null) }
    sessionFor?.let { SessionSheet(ui, it.agent, it) { sessionFor = null } }
    var history by remember { mutableStateOf(false) }
    if (history) HistoryDialog(ui) { history = false }
    var stopAgent by remember { mutableStateOf<String?>(null) }
    stopAgent?.let { StopDialog(ui, it) { stopAgent = null } }
    Panel(modifier) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Label(tr("Agentes"), C.text); Spacer(Modifier.weight(1f))
            if (ui.stale) Text(tr("sin confirmar"), color = C.amber, fontSize = 12.sp)
            Text(tr("Historial ›"), color = C.cyan, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                modifier = Modifier.clickable { history = true }.padding(start = 10.dp, top = 4.dp, bottom = 4.dp))
        }
        Spacer(Modifier.height(6.dp))
        val agents = ui.snap?.agents.orEmpty()
        if (agents.isEmpty()) {
            Text(if (ui.snap == null) tr("Sin datos del Mac todavía.") else tr("Todo tranquilo. No hay sesiones de Claude Code ni Codex con actividad."),
                color = C.text2, fontSize = 16.sp, lineHeight = 23.sp)
            ui.snap?.integrations?.filter { (it.id == "claude" || it.id == "codex") && it.status != "connected" }?.forEach {
                Text("◐ ${it.name}: ${it.note}", color = C.amber, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
            }
            return@Panel
        }
        Column(Modifier.verticalScroll(rememberScrollState()).alpha(if (ui.stale) 0.55f else 1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            agents.take(12).forEach { a ->
                val st = agentState(if (ui.stale && a.state == "working") "unknown" else a.state)
                val request = ui.pending.firstOrNull { it.sessionKey == a.key }
                Column(
                    Modifier.fillMaxWidth().heightIn(min = 54.dp).clip(RoundedCornerShape(15.dp)).background(C.surface2)
                        .clickable(enabled = onPick != null && request != null) { request?.let { onPick?.invoke(it.id) } }
                        .padding(horizontal = 11.dp, vertical = 6.dp),
                ) {
                    val narrow = isPortrait()
                    val actions: @Composable () -> Unit = {
                        // Las conversaciones de ChatGPT en la nube solo informan actividad: no admiten controles de sesión.
                        if (a.agent != "chatgpt") Text("⚙ " + (a.effort?.let { effortName(it) } ?: tr("Sesión")), color = C.cyan, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1,
                            modifier = Modifier.clip(RoundedCornerShape(9.dp)).background(C.cyanDim).clickable { sessionFor = a }.padding(horizontal = 9.dp, vertical = 8.dp))
                        if (canStop(a) && !ui.stale) {
                            Spacer(Modifier.width(5.dp))
                            Text("■", color = C.red, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold,
                                modifier = Modifier.clip(RoundedCornerShape(9.dp)).background(C.redDim).clickable { stopAgent = a.agent }.padding(horizontal = 11.dp, vertical = 7.dp))
                        }
                    }
                    val dismiss: @Composable () -> Unit = {
                        if (!ui.stale && canDismiss(a, ui.pending)) {
                            Spacer(Modifier.width(5.dp))
                            DismissButton { ui.send(ClientCommand("dismiss", op = "agent", actionId = a.key)) }
                        }
                    }
                    // La primera línea es solo del proyecto: con los botones al lado, el nombre salía cortado.
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        AgentBadge(a.agent); Spacer(Modifier.width(7.dp))
                        Text(projectLabel(a.project), color = C.text, fontSize = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                        Spacer(Modifier.width(6.dp))
                        Text(ago(a.lastActivity, ui.conn.clockOffsetSec), color = C.text3, fontSize = 11.sp, maxLines = 1)
                    }
                    val extra = listOfNotNull(a.mode?.let { modeName(it) }, a.detail, surfaceLabel(a.surface)).joinToString(" · ")
                    val state: @Composable () -> Unit = { Text("${st.icon} ${st.label}", color = st.color, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
                    if (narrow) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            state()
                            if (extra.isNotBlank()) Text("  ·  $extra", color = C.text3, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Row(Modifier.padding(top = 5.dp), verticalAlignment = Alignment.CenterVertically) { actions(); dismiss() }
                    } else Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                        // En horizontal: estado y detalle a la izquierda; los botones, a su derecha.
                        Column(Modifier.weight(1f).padding(end = 6.dp)) {
                            state()
                            if (extra.isNotBlank()) Text(extra, color = C.text3, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        actions(); dismiss()
                    }
                }
            }
        }
    }
}

/** Se puede quitar del panel una sesión que no trabaja ni espera un permiso o una respuesta. El Mac lo comprueba otra vez. */
fun canDismiss(a: com.nciautomation.dock.net.AgentSession, pending: List<PendingRequest>) =
    a.state != "working" && a.state != "permission" && pending.none { it.sessionKey == a.key && it.kind != "idle" }

/** Quita un elemento de las listas del dock; no borra nada en el Mac. */
@Composable
fun DismissButton(onClick: () -> Unit) {
    Text("✕", color = C.text2, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold,
        modifier = Modifier.clip(RoundedCornerShape(9.dp)).background(C.surface).clickable(onClickLabel = tr("Quitar del dock"), onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 7.dp))
}

/** Botones que nombra el Mac; el teléfono los traduce. */
private val OPEN_LABELS = listOf(trMark("Abrir solicitud"), trMark("Abrir VS Code"), trMark("Abrir Codex"), trMark("Abrir Claude"))

/** El Mac usa «Sin proyecto» como identificador; solo se traduce al mostrarlo. */
fun projectLabel(p: String) = if (p == trMark("Sin proyecto")) tr(p) else p

fun surfaceLabel(s: String?) = when (s) { "desktop" -> tr("app de escritorio"); "vscode" -> "VS Code"; "terminal" -> tr("terminal"); "cursor" -> "Cursor"; else -> null }

@Composable
fun DecisionPanel(r: PendingRequest, all: List<PendingRequest>, conn: ConnState, app: DockApp, onSelect: (String) -> Unit, demo: Boolean,
    enabled: Boolean = true, onAnswer: (() -> Unit)? = null, allowBypass: Boolean = false, chooseMode: Boolean = false) {
    var confirm by remember { mutableStateOf<String?>(null) }
    var mode by remember(r.id) { mutableStateOf<String?>(null) }
    var bypassSure by remember(r.id) { mutableStateOf(false) }
    var details by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    val agentName = if (r.agent == "claude") "Claude" else "Codex"
    val connected = conn.link == Link.CONNECTED
    Panel(Modifier.fillMaxSize(), accent = C.amber) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AgentBadge(r.agent); Spacer(Modifier.width(8.dp))
            val kind = when (r.kind) { "permission" -> tr("Permiso solicitado"); "question" -> tr("Pregunta"); else -> tr("Esperando respuesta") }
            Text("! $kind", color = C.amber, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.weight(1f))
            Text(ago(r.createdAt, conn.clockOffsetSec), color = C.text3, fontSize = 13.sp)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(projectLabel(r.project), color = C.text, fontSize = 28.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (all.size > 1) {
                    val next = all[(all.indexOfFirst { it.id == r.id } + 1) % all.size]
                    Text(tr("+{0} más ›", all.size - 1), color = C.amber, fontSize = 14.sp, fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.clip(RoundedCornerShape(14.dp)).background(C.amberDim).clickable { onSelect(next.id) }.padding(horizontal = 11.dp, vertical = 11.dp))
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(r.title, color = C.text2, fontSize = 16.sp, maxLines = 1, modifier = Modifier.weight(1f), overflow = TextOverflow.Ellipsis)
                TextButton(onClick = { details = true }, modifier = Modifier.heightIn(min = 40.dp)) { Text(tr("Ver todo ›"), color = C.cyan, fontSize = 15.sp) }
            }
            Text(r.summary, color = C.text, fontSize = 16.sp, fontFamily = Mono, maxLines = 2, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.fillMaxWidth().background(C.well, RoundedCornerShape(13.dp)).clickable { details = true }.padding(horizontal = 11.dp, vertical = 9.dp))
            val where = if (r.openTarget.precision != "exact") tr(" Proyecto: «{0}».", r.project) else ""
            Text(when {
                r.canDecideFromDock && r.kind == "question" -> tr("Puedes responder aquí o en {0}: gana la primera respuesta.", agentName)
                !r.canDecideFromDock && r.why == "noHook" -> tr("Esta solicitud no llegó por el hook de NCI Dock (la sesión se abrió antes de conectarlo). Respóndela en {0}; si reinicias esa sesión, la próxima sí se podrá aprobar aquí.{1}", agentName, where)
                !r.canDecideFromDock && r.why == "off" -> tr("Responder desde el dock está apagado en el Mac (menú de NCI Dock › Responder a Claude desde el dock). Respóndela en {0}.{1}", agentName, where)
                !r.canDecideFromDock && r.why == "codexBusy" -> tr("Codex solo espera al dock cuando el Mac está inactivo. Respóndela en {0}.{1}", agentName, where)
                !r.canDecideFromDock && r.why == "closed" -> tr("{0} dejó de esperar aquí (la respondiste allí o se canceló). Si el diálogo sigue abierto, respóndelo en {0}.{1}", agentName, where)
                !r.canDecideFromDock && r.why == "expired" -> tr("Pasaron 10 minutos esperando aquí. Respóndela en {0}.{1}", agentName, where)
                !r.canDecideFromDock && r.kind == "permission" -> tr("Solo se puede responder en {0}.{1}", agentName, where)
                !r.canDecideFromDock -> tr("Contesta en {0}.{1}", agentName, where)
                else -> tr("En el Mac, selecciona «{0}» si la abres allí.", r.project)
            }, color = C.text2, fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 6.dp))
            // Cambio de modo oficial de Claude Code: solo junto con una aprobación y para esa sesión.
            if (chooseMode && r.agent == "claude" && r.kind == "permission" && r.canDecideFromDock) {
                Text(tr("Al aprobar, cambiar el modo de la sesión:"), color = C.text3, fontSize = 12.sp, modifier = Modifier.padding(top = 8.dp))
                val options = listOf<Pair<String?, String>>(null to tr("Sin cambio"), "default" to tr("Preguntar"), "acceptEdits" to tr("Ediciones"), "plan" to tr("Plan"), "auto" to tr("Auto")) +
                    if (allowBypass) listOf("bypassPermissions" to tr("Omitir ⚠")) else emptyList()
                options.chunked(if (isPortrait()) 3 else options.size).forEach { line -> Row(Modifier.padding(top = 4.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                    line.forEach { (id, label) ->
                        val on = mode == id
                        val tint = if (id == "bypassPermissions") C.red else C.cyan
                        Box(Modifier.weight(1f).heightIn(min = 42.dp).clip(RoundedCornerShape(12.dp)).background(if (on) tint.copy(alpha = 0.28f) else C.surface2)
                            .border(1.dp, if (on) tint else C.line, RoundedCornerShape(12.dp)).clickable { mode = id; bypassSure = false }.padding(horizontal = 3.dp), contentAlignment = Alignment.Center) {
                            Text(label, color = C.text, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                        }
                    }
                } }
            }
        }
        Spacer(Modifier.height(6.dp))
        val answers: @Composable RowScope.() -> Unit = {
            if (r.canDecideFromDock && r.kind == "permission") {
                SecondaryButton(tr("Rechazar"), Modifier.weight(0.95f), color = C.red, compact = true) { if (enabled) confirm = "deny" }
                PrimaryButton(tr("Aprobar…"), Modifier.weight(1.1f), enabled = enabled && (connected || demo)) { confirm = "allow" }
            }
            if (r.canDecideFromDock && r.kind == "question" && onAnswer != null) PrimaryButton(tr("Responder…"), Modifier.weight(1.4f), color = C.cyan) { onAnswer() }
        }
        val others: @Composable RowScope.() -> Unit = {
            SecondaryButton(if (r.canDecideFromDock && r.openTarget.label == "Abrir VS Code") "VS Code ↗" else tr(r.openTarget.label), Modifier.weight(1.15f), compact = true) { app.repo.send(ClientCommand("open", requestId = r.id)) }
            if (!r.canDecideFromDock) phoneApp(ctx, r.agent)?.let { (label, pkg) ->
                SecondaryButton(label, Modifier.weight(1f), color = C.text2, compact = true) {
                    ctx.packageManager.getLaunchIntentForPackage(pkg)?.let { ctx.startActivity(it.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
                }
            }
        }
        val line: @Composable (@Composable RowScope.() -> Unit) -> Unit = { content ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp), content = content)
        }
        if (isPortrait()) {
            if (r.canDecideFromDock && (r.kind == "permission" || (r.kind == "question" && onAnswer != null))) { line(answers); Spacer(Modifier.height(6.dp)) }
            line(others)
        } else line { answers(); others() }
    }
    if (details) DockDialog(onDismissRequest = { details = false }, containerColor = C.surface,
        title = { Text("$agentName · ${r.project}", color = C.text) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            Text(r.title, color = C.text2, fontSize = 15.sp)
            Text(r.fullAction.ifBlank { r.summary }, color = C.text, fontFamily = Mono, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
            Text(tr("Carpeta: {0}", r.cwd), color = C.text3, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
        } },
        confirmButton = { DialogButton(onClick = { details = false }) { Text(tr("Cerrar"), color = C.cyan) } })
    confirm?.let { d ->
        val allow = d == "allow"
        DockDialog(onDismissRequest = { confirm = null }, containerColor = C.surface,
            title = { Text(if (allow) tr("¿Aprobar en {0}?", agentName) else tr("¿Rechazar en {0}?", agentName), color = C.text) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(tr("Proyecto: {0}", r.project), color = C.text2, fontSize = 15.sp)
                Text(r.fullAction.ifBlank { r.summary }, color = C.text, fontFamily = Mono, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
                if (allow && r.partial) Text(tr("⚠ La acción es muy larga y aquí se ve recortada. Aprueba solo si confías en ella; si dudas, rechaza o revísala en {0}.", agentName),
                    color = C.amber, fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
                Text(if (allow) tr("Se entregará la aprobación a la sesión que la solicitó. Solo afecta a esta acción.") else tr("El agente recibirá el rechazo y seguirá sin ejecutar esta acción."),
                    color = C.text3, fontSize = 13.sp, modifier = Modifier.padding(top = 8.dp))
                if (allow && mode != null) Text(tr("Además, la sesión pasará a «{0}».", modeName(mode)), color = if (mode == "bypassPermissions") C.red else C.cyan,
                    fontSize = 14.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp))
                if (allow && mode == "bypassPermissions") {
                    Text(tr("El agente podrá borrar, publicar o enviar sin preguntarte. Solo tendrá efecto si la sesión admite este modo."), color = C.red, fontSize = 13.sp)
                    Row(Modifier.padding(top = 6.dp).clickable { bypassSure = !bypassSure }.padding(vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(if (bypassSure) "☑" else "☐", color = C.red, fontSize = 20.sp)
                        Text(tr("  Entiendo el riesgo y quiero omitir los permisos"), color = C.text, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    }
                }
            } },
            confirmButton = { DialogButton(enabled = !(allow && mode == "bypassPermissions" && !bypassSure), onClick = {
                confirm = null
                if (demo) app.repo.showToast(tr("Demostración: no se envió nada"), true)
                else app.repo.send(ClientCommand("decision", requestId = r.id, decision = d, mode = if (d == "allow") mode else null))
            }, modifier = Modifier.heightIn(min = 48.dp)) { Text(if (allow) tr("Aprobar") else tr("Rechazar"), color = if (allow) C.cyan else C.red, fontSize = 17.sp, fontWeight = FontWeight.Bold) } },
            dismissButton = { DialogButton(onClick = { confirm = null }, modifier = Modifier.heightIn(min = 48.dp)) { Text(tr("Cancelar"), color = C.text2, fontSize = 17.sp) } })
    }
}

fun phoneApp(ctx: android.content.Context, agent: String): Pair<String, String>? {
    val (label, pkg) = if (agent == "claude") tr("Claude (teléfono)") to "com.anthropic.claude" else tr("ChatGPT (teléfono)") to "com.openai.chatgpt"
    return if (ctx.packageManager.getLaunchIntentForPackage(pkg) != null) label to pkg else null
}


@Composable
fun ProcessesScreen(act: MainActivity, app: DockApp) {
    val procs by app.repo.processes.collectAsState()
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout).padding(16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            SecondaryButton(tr("‹ Volver")) { act.go(Screen.Dashboard) }
            Spacer(Modifier.width(12.dp))
            Text(tr("Procesos con mayor consumo"), color = C.text, fontSize = if (isPortrait()) 16.sp else 20.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 2, modifier = Modifier.weight(1f))
            SecondaryButton(tr("Actualizar")) { app.repo.requestProcesses() }
        }
        Spacer(Modifier.height(10.dp))
        val list = procs
        if (list == null) Text(tr("Midiendo en el Mac…"), color = C.text2, fontSize = 16.sp)
        else Column(Modifier.verticalScroll(rememberScrollState())) {
            list.forEach { p ->
                Row(Modifier.fillMaxWidth().heightIn(min = 44.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(p.name, color = C.text, fontSize = 17.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text("${p.cpuPercent} % CPU", color = if (p.cpuPercent > 80) C.amber else C.text2, fontSize = 16.sp, style = Tabular, modifier = Modifier.width(if (isPortrait()) 84.dp else 120.dp))
                    Text("${p.memoryMB.toInt()} MB", color = C.text2, fontSize = 16.sp, style = Tabular, modifier = Modifier.width(if (isPortrait()) 72.dp else 100.dp))
                }
            }
        }
    }
}

/**
 * Aviso de versión nueva dentro del propio dock: descargar, comprobar la huella e instalar sin salir a GitHub.
 * Aparece solo con la app en pantalla; «Más tarde» lo oculta hasta la próxima vez que se abra la app.
 */
@Composable
fun UpdatePrompt(act: MainActivity, app: DockApp) {
    val st by app.updates.state.collectAsState()
    val info = st.newer ?: return
    if (act.updateDismissed == info.version || act.decisionShown) return
    val busy = st is com.nciautomation.dock.data.UpdateState.Downloading
    Box(Modifier.fillMaxSize().background(Color(0x99000000)).clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) {}, contentAlignment = Alignment.Center) {
        Panel(Modifier.widthIn(max = 380.dp).padding(16.dp), accent = C.green, pad = 18.dp) {
            Text(tr("Hay una actualización disponible"), color = C.green, fontSize = 13.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.6.sp)
            Text("NCI Dock ${info.version}", color = C.text, fontSize = 20.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(top = 4.dp))
            if (info.notes.isNotBlank()) Text(info.notes, color = C.text2, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 6.dp))
            Spacer(Modifier.height(14.dp))
            when (val s = st) {
                is com.nciautomation.dock.data.UpdateState.Downloading -> {
                    Text(tr("Descargando {0} · {1} %", s.info.version, s.percent), color = C.cyan, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                    Box(Modifier.padding(top = 8.dp).fillMaxWidth().height(6.dp).background(Color(0x1FFFFFFF), CircleShape)) {
                        Box(Modifier.fillMaxWidth(s.percent / 100f).height(6.dp).background(C.cyan, CircleShape))
                    }
                }
                is com.nciautomation.dock.data.UpdateState.Ready -> {
                    Text(tr("Descargada y verificada. Android te pedirá confirmar la instalación; tus datos y el emparejamiento se conservan."), color = C.text2, fontSize = 14.sp)
                    Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SecondaryButton(tr("Después"), Modifier.weight(1f)) { act.updateDismissed = info.version }
                        PrimaryButton(tr("Instalar ahora"), Modifier.weight(1.4f), color = C.green) { app.updates.install() }
                    }
                }
                else -> Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryButton(tr("Después"), Modifier.weight(1f)) { act.updateDismissed = info.version }
                    PrimaryButton(tr("Descargar"), Modifier.weight(1.4f), color = C.green) { app.updates.download() }
                }
            }
            if (busy) SecondaryButton(tr("Después"), Modifier.padding(top = 10.dp).fillMaxWidth(), compact = true) { act.updateDismissed = info.version }
        }
    }
}
