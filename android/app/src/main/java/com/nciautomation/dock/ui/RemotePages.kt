package com.nciautomation.dock.ui

import androidx.compose.foundation.layout.widthIn
import com.nciautomation.dock.data.tr
import android.os.SystemClock
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.input.pointer.util.VelocityTracker
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.positionChange
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nciautomation.dock.net.ClientCommand
import com.nciautomation.dock.net.RunningApp
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.math.abs
import kotlin.math.hypot

// MARK: Apps abiertas

@Composable
fun AppsPage(ui: Ui) {
    var tab by rememberSaveable { mutableStateOf("abiertas") }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().height(48.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            listOf("abiertas" to tr("Abiertas"), "todas" to tr("Todas las apps")).forEach { (id, label) ->
                if (tab == id) PrimaryButton(label) {} else SecondaryButton(label) { tab = id }
            }
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.weight(1f).fillMaxWidth()) { if (tab == "todas") LauncherTab(ui) else OpenAppsTab(ui) }
    }
}

/** Lanzador: la lista la construye el Mac. Toque = abrir; mantener pulsado = fijar o quitar de favoritas. */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
@Composable
private fun LauncherTab(ui: Ui) {
    val live by ui.app.repo.installed.collectAsState()
    var query by rememberSaveable { mutableStateOf("") }
    if (!ui.demo) LaunchedEffect(ui.conn.link) { ui.app.repo.requestInstalled() }
    val all = if (ui.demo) DemoData.installed else live.orEmpty()
    val favorites = ui.settings.favorites
    val shown = all.filter { query.isBlank() || it.name.contains(query.trim(), ignoreCase = true) }.sortedBy { it.key !in favorites }
    Panel(Modifier.fillMaxSize().alpha(if (ui.stale) 0.5f else 1f), pad = 10.dp) {
        val portrait = isPortrait()
        val search: @Composable (Modifier) -> Unit = { m ->
            OutlinedTextField(query, { query = it.take(40) }, placeholder = { Text(tr("Buscar app")) }, singleLine = true, modifier = m.height(52.dp))
        }
        val hint: @Composable () -> Unit = { Text(tr("{0} apps · toca para abrir · mantén para fijar ★", shown.size), color = C.text3, fontSize = 12.sp, maxLines = 2) }
        if (portrait) { search(Modifier.fillMaxWidth()); hint() }
        else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) { search(Modifier.width(260.dp)); hint() }
        if (all.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text(tr("Consultando el Mac…"), color = C.text2) }
        else LazyVerticalGrid(GridCells.Fixed(if (portrait) 4 else 8), Modifier.fillMaxSize().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(shown, key = { it.key }) { a ->
                val fav = a.key in favorites
                Column(Modifier.height(76.dp).clip(RoundedCornerShape(14.dp)).background(if (fav) C.cyanDim else C.surface2)
                    .border(1.dp, if (fav) C.cyan.copy(alpha = 0.6f) else C.line, RoundedCornerShape(14.dp))
                    .combinedClickable(enabled = !ui.stale,
                        onClick = { ui.send(ClientCommand("launch", appKey = a.key)) },
                        onLongClick = { ui.app.settings.update { it.copy(favorites = if (fav) it.favorites - a.key else it.favorites + a.key) } })
                    .padding(horizontal = 3.dp, vertical = 5.dp), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                    val img = ui.app.repo.icons[a.key]
                    if (img != null) Image(img, a.name, Modifier.size(36.dp))
                    else Box(Modifier.size(36.dp).background(C.cyanDim, RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) { Text(a.name.take(1), color = C.cyan, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold) }
                    Text((if (fav) "★ " else "") + a.name, color = C.text, fontSize = 10.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
                }
            }
        }
    }
}

@Composable
private fun OpenAppsTab(ui: Ui) {
    val live by ui.app.repo.apps.collectAsState()
    val apps = if (ui.demo) DemoData.apps else live.orEmpty()
    var selected by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmQuit by remember { mutableStateOf<RunningApp?>(null) }
    // Solo se consulta mientras la página está a la vista.
    if (!ui.demo) LaunchedEffect(ui.conn.link) { while (true) { ui.app.repo.requestApps(); delay(3000) } }
    val current = apps.firstOrNull { it.key == selected } ?: apps.firstOrNull()
    fun act(a: RunningApp, op: String) = ui.send(ClientCommand("appcmd", op = op, pid = a.pid, appKey = a.key, known = ui.app.repo.icons.keys.toList()))

    val portrait = isPortrait()
    val list: @Composable (Modifier) -> Unit = { mod ->
        Panel(mod, pad = 10.dp) {
            Row { Label(tr("Apps abiertas en el Mac"), C.text); Spacer(Modifier.weight(1f)); Text("${apps.size}", color = C.text3, fontSize = 12.sp) }
            if (apps.isEmpty()) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text(if (ui.stale) tr("Sin conexión con el Mac.") else tr("Consultando el Mac…"), color = C.text2, fontSize = 15.sp)
            } else LazyVerticalGrid(GridCells.Fixed(if (portrait) 4 else 5), Modifier.fillMaxSize().padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                items(apps, key = { "${it.key}:${it.pid}" }) { a ->
                    val on = a.key == current?.key
                    Column(Modifier.height(80.dp).clip(RoundedCornerShape(15.dp)).background(if (on) C.cyanDim else C.surface2)
                        .border(1.dp, if (on) C.cyan else C.line, RoundedCornerShape(15.dp))
                        .clickable(enabled = !ui.stale) { selected = a.key }.padding(horizontal = 4.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center) {
                        AppIcon(ui, a, 38)
                        Text(a.name, color = if (a.hidden || a.minimized) C.text3 else C.text, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                    }
                }
            }
        }
    }
    val detail: @Composable (Modifier) -> Unit = { mod ->
        Panel(mod, pad = 12.dp) {
            val a = current
            if (a == null) { Text(tr("Toca una app para ver sus opciones."), color = C.text2, fontSize = 14.sp); return@Panel }
            Row(verticalAlignment = Alignment.CenterVertically) {
                AppIcon(ui, a, 42)
                Column(Modifier.padding(start = 9.dp)) {
                    Text(a.name, color = C.text, fontSize = 17.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(when { a.active -> tr("En primer plano"); a.minimized -> tr("Minimizada"); a.hidden -> tr("Oculta"); else -> tr("Abierta") },
                        color = if (a.active) C.green else C.text3, fontSize = 12.sp)
                }
            }
            Spacer(Modifier.weight(1f))
            PrimaryButton(tr("Abrir"), Modifier.fillMaxWidth(), color = C.cyan, enabled = !ui.stale) { act(a, "activate") }
            Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SecondaryButton(tr("Minimizar"), Modifier.weight(1f), compact = true) { act(a, "minimize") }
                SecondaryButton(tr("Ocultar"), Modifier.weight(1f), compact = true) { act(a, "hide") }
            }
            if (a.canQuit) SecondaryButton(tr("Cerrar app"), Modifier.fillMaxWidth().padding(top = 8.dp), color = C.red, compact = true) { confirmQuit = a }
        }
    }
    if (portrait) Column(Modifier.fillMaxSize().alpha(if (ui.stale) 0.5f else 1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        list(Modifier.fillMaxWidth().weight(1f))
        detail(Modifier.fillMaxWidth().height(240.dp))
    } else Row(Modifier.fillMaxSize().alpha(if (ui.stale) 0.5f else 1f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        list(Modifier.weight(0.66f).fillMaxHeight())
        detail(Modifier.weight(0.34f).fillMaxHeight())
    }
    confirmQuit?.let { a ->
        DockDialog(onDismissRequest = { confirmQuit = null }, containerColor = C.surface,
            title = { Text(tr("¿Cerrar {0}?", a.name), color = C.text) },
            text = { Text(tr("Se pide un cierre normal: si hay cambios sin guardar, la app lo preguntará en el Mac."), color = C.text2) },
            confirmButton = { DialogButton({ confirmQuit = null; act(a, "quit") }, Modifier.heightIn(min = 48.dp)) { Text(tr("Cerrar app"), color = C.red, fontSize = 17.sp) } },
            dismissButton = { DialogButton({ confirmQuit = null }, Modifier.heightIn(min = 48.dp)) { Text(tr("Cancelar"), color = C.text2, fontSize = 17.sp) } })
    }
}

@Composable
private fun AppIcon(ui: Ui, a: RunningApp, size: Int) {
    val img = ui.app.repo.icons[a.key]
    if (img != null) Image(img, a.name, Modifier.size(size.dp))
    else Box(Modifier.size(size.dp).background(C.cyanDim, RoundedCornerShape((size / 4).dp)), contentAlignment = Alignment.Center) {
        Text(a.name.take(1).uppercase(), color = C.cyan, fontSize = (size / 2).sp, fontWeight = FontWeight.ExtraBold)
    }
}

// MARK: Control remoto

@Composable
fun RemotePage(ui: Ui) {
    var mode by rememberSaveable { mutableStateOf("trackpad") }
    val state = ui.snap?.remote
    val on = state?.enabled == true && !ui.stale
    Column(Modifier.fillMaxSize()) {
        val modes = listOf(Choice("trackpad", "Trackpad"), Choice("teclado", tr("Teclado")), Choice("diapos", tr("Diapositivas")))
        val status: @Composable () -> Unit = {
            if (on) StatusPill(tr("Control activo"), C.green, "●")
            else StatusPill(if (state?.allowed == false) tr("Falta Accesibilidad en el Mac") else tr("Apagado en el Mac"), C.amber, "!")
        }
        if (isPortrait()) {
            ChoiceBar(modes, mode) { mode = it }
            Box(Modifier.padding(top = 6.dp)) { status() }
        } else Row(Modifier.fillMaxWidth().height(48.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ChoiceBar(modes, mode, Modifier.width(390.dp)) { mode = it }
            Spacer(Modifier.weight(1f))
            status()
        }
        Spacer(Modifier.height(8.dp))
        Box(Modifier.weight(1f).fillMaxWidth()) {
            Box(Modifier.fillMaxSize().alpha(if (on) 1f else 0.28f)) {
                when (mode) {
                    "teclado" -> KeyboardMode(ui, on)
                    "diapos" -> SlidesMode(ui, on)
                    else -> TrackpadMode(ui, on)
                }
            }
            if (!on) Panel(Modifier.align(Alignment.Center).padding(horizontal = 12.dp).widthIn(max = 480.dp).fillMaxWidth(), accent = C.amber, pad = 16.dp) {
                Text(tr("El control remoto está apagado"), color = C.text, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                Text(if (ui.stale) tr("Sin conexión con el Mac.") else tr("En el Mac: icono de NCI Dock en la barra de menús › «Activar control remoto». Se apaga solo tras 10 minutos sin uso o al bloquear la pantalla."),
                    color = C.text2, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

private fun remote(ui: Ui, op: String, key: String? = null, mods: List<String>? = null, text: String? = null) =
    ui.send(ClientCommand("remote", op = op, key = key, mods = mods, text = text))

@Composable
private fun RowScope.KeyButton(label: String, enabled: Boolean, weight: Float = 1f, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    Box(Modifier.weight(weight).fillMaxHeight().pressScale(src, 0.94f).clip(RoundedCornerShape(15.dp))
        .background(Brush.verticalGradient(listOf(Color(0x1FFFFFFF), Color(0x0BFFFFFF))))
        .border(1.dp, Brush.verticalGradient(listOf(Color(0x33FFFFFF), Color(0x12FFFFFF))), RoundedCornerShape(15.dp))
        .clickable(src, LocalIndication.current, enabled = enabled, role = Role.Button, onClick = onClick).padding(4.dp), contentAlignment = Alignment.Center) {
        Text(label, color = C.text, fontSize = 14.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2)
    }
}

@Composable
private fun ColumnScope.KeyRow(content: @Composable RowScope.() -> Unit) =
    Row(Modifier.fillMaxWidth().weight(1f), horizontalArrangement = Arrangement.spacedBy(6.dp), content = content)

@Composable
private fun TrackpadMode(ui: Ui, on: Boolean) {
    val keys: @Composable (Modifier) -> Unit = { mod ->
        Column(mod, verticalArrangement = Arrangement.spacedBy(6.dp)) {
            KeyRow { KeyButton(tr("Clic"), on) { remote(ui, "click") }; KeyButton(tr("Clic derecho"), on) { remote(ui, "rightclick") } }
            KeyRow { KeyButton("Esc", on) { remote(ui, "key", "escape") }; KeyButton(tr("Intro ↵"), on) { remote(ui, "key", "return") } }
            KeyRow { KeyButton(tr("Cambiar app ⌘⇥"), on) { remote(ui, "key", "tab", listOf("cmd")) }; KeyButton("Mission Control", on) { remote(ui, "key", "up", listOf("ctrl")) } }
            KeyRow { KeyButton(tr("◀ Escritorio"), on) { remote(ui, "key", "left", listOf("ctrl")) }; KeyButton(tr("Escritorio ▶"), on) { remote(ui, "key", "right", listOf("ctrl")) } }
        }
    }
    if (isPortrait()) Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Trackpad(ui, on, Modifier.fillMaxWidth().weight(1f))
        keys(Modifier.fillMaxWidth().height(234.dp))
    } else Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Trackpad(ui, on, Modifier.weight(0.64f).fillMaxHeight())
        keys(Modifier.weight(0.36f).fillMaxHeight())
    }
}

/**
 * Gestos: un dedo mueve; toque = clic (dos seguidos = doble clic); dos dedos desplazan la página del Mac (con inercia
 * al soltar); toque con dos dedos = clic derecho; mantener pulsado y mover = arrastrar.
 */
@Composable
private fun Trackpad(ui: Ui, on: Boolean, modifier: Modifier) {
    val haptic = LocalHapticFeedback.current
    val current by rememberUpdatedState(ui)
    val scope = rememberCoroutineScope()
    var dragging by remember { mutableStateOf(false) }
    var scrolling by remember { mutableStateOf(false) }
    var glide by remember { mutableStateOf<Job?>(null) }
    DisposableEffect(Unit) { onDispose { glide?.cancel(); if (dragging) remote(current, "dragend") } }
    fun pointer(op: String, dx: Float, dy: Float) { if (!current.demo) current.app.repo.pointer(op, dx.toDouble(), dy.toDouble()) }
    val shape = RoundedCornerShape(22.dp)
    val edge = when { dragging -> C.amber; scrolling -> C.cyan; else -> null }
    Box(
        modifier.clip(shape).background(Brush.verticalGradient(listOf(Color(0x1AFFFFFF), Color(0x0AFFFFFF))))
            .border(1.dp, edge?.let { SolidColor(it.copy(alpha = 0.8f)) } ?: Brush.verticalGradient(listOf(Color(0x2EFFFFFF), Color(0x0FFFFFFF))), shape)
            .specular(alpha = 0.45f)
            .pointerInput(on) {
                if (!on) return@pointerInput
                val slop = 6.dp.toPx()
                awaitEachGesture {
                    val first = awaitFirstDown()
                    first.consume()
                    // Un toque nuevo detiene la inercia anterior, como en un trackpad real.
                    glide?.cancel(); glide = null
                    val started = SystemClock.uptimeMillis()
                    var travelled = 0f
                    var fingers = 1
                    var longPressChecked = false
                    val velocity = VelocityTracker()
                    var cx = 0f; var cy = 0f
                    while (true) {
                        val waitHold = !longPressChecked && fingers == 1 && travelled < slop
                        val event = if (waitHold) withTimeoutOrNull(450L - (SystemClock.uptimeMillis() - started).coerceAtMost(449L)) { awaitPointerEvent() }
                        else awaitPointerEvent()
                        if (event == null) { // pulsación larga: empieza el arrastre
                            longPressChecked = true
                            dragging = true
                            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                            remote(current, "dragstart")
                            continue
                        }
                        val pressed = event.changes.filter { it.pressed }
                        if (pressed.isEmpty()) { event.changes.forEach { it.consume() }; break }
                        if (pressed.size >= 2 && fingers < 2 && !dragging) {
                            // Entra el segundo dedo: a partir de aquí el gesto desplaza.
                            fingers = 2
                            scrolling = true
                            velocity.resetTracking()
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        }
                        fingers = maxOf(fingers, pressed.size)
                        // Solo cuentan los dedos que ya estaban apoyados: el que acaba de entrar no aporta movimiento.
                        val moving = pressed.filter { it.previousPressed }
                        var sx = 0f; var sy = 0f
                        moving.forEach { c -> val d = c.positionChange(); sx += d.x; sy += d.y }
                        pressed.forEach { it.consume() }
                        if (moving.isNotEmpty()) { sx /= moving.size; sy /= moving.size }
                        cx += sx; cy += sy
                        velocity.addPosition(event.changes.first().uptimeMillis, Offset(cx, cy))
                        travelled += hypot(sx, sy)
                        if (travelled >= slop && (sx != 0f || sy != 0f)) {
                            val dpx = sx / density; val dpy = sy / density
                            if (fingers >= 2) pointer("scroll", dpx * ScrollPhysics.GAIN, dpy * ScrollPhysics.GAIN)
                            else {
                                // Aceleración suave: gestos lentos precisos, gestos rápidos recorren la pantalla.
                                val boost = current.settings.pointerSpeed * (1f + (abs(dpx) + abs(dpy)).coerceAtMost(24f) / 12f)
                                pointer("move", dpx * boost, dpy * boost)
                            }
                        }
                    }
                    if (!current.demo) current.app.repo.flushPointer()
                    when {
                        dragging -> { dragging = false; remote(current, "dragend") }
                        travelled < slop && SystemClock.uptimeMillis() - started < 350 -> remote(current, if (fingers >= 2) "rightclick" else "click")
                        fingers >= 2 && travelled >= slop -> {
                            val v = velocity.calculateVelocity()
                            val steps = ScrollPhysics.momentum(v.x / density, v.y / density)
                            if (steps.isNotEmpty()) glide = scope.launch {
                                try {
                                    for ((dx, dy) in steps) { pointer("scroll", dx * ScrollPhysics.GAIN, dy * ScrollPhysics.GAIN); delay(ScrollPhysics.FRAME_MS) }
                                } finally { if (!current.demo) current.app.repo.flushPointer(); scrolling = false }
                            }
                        }
                    }
                    if (glide?.isActive != true) scrolling = false
                }
            },
        contentAlignment = Alignment.BottomCenter,
    ) {
        // Riel de desplazamiento: aparece mientras dos dedos mueven la página.
        if (scrolling) Box(Modifier.align(Alignment.CenterEnd).padding(end = 10.dp).width(4.dp).fillMaxHeight(0.55f)
            .background(Brush.verticalGradient(listOf(Color.Transparent, C.cyan, Color.Transparent)), RoundedCornerShape(2.dp)))
        Text(if (dragging) tr("Arrastrando: levanta el dedo para soltar") else tr("Toque = clic · 2 dedos = desplazar o clic derecho · mantener = arrastrar"),
            color = if (dragging) C.amber else C.text3, fontSize = 11.sp, modifier = Modifier.padding(bottom = 8.dp, start = 8.dp, end = 8.dp), textAlign = TextAlign.Center)
    }
}

@Composable
private fun KeyboardMode(ui: Ui, on: Boolean) {
    // Lo que se escribe llega al Mac al instante: cada letra, cada borrado y el Intro. El campo solo refleja lo
    // escrito desde el último Intro; el texto vive en la ventana activa del Mac.
    var field by remember { mutableStateOf(TextFieldValue("")) }
    fun change(v: TextFieldValue) {
        if (!on) return
        val edit = LiveTyping.diff(field.text, v.text)
        repeat(edit.deletes) { remote(ui, "key", "delete") }
        if (edit.insert.isNotEmpty()) remote(ui, "text", text = edit.insert)
        val shown = LiveTyping.mirror(v.text)
        field = TextFieldValue(shown, TextRange(shown.length))
    }
    fun enter() { if (on) { remote(ui, "key", "return"); field = TextFieldValue("") } }
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        OutlinedTextField(field, ::change, label = { Text(tr("Se escribe en el Mac al instante · Intro = Intro")) }, singleLine = true, enabled = on,
            modifier = Modifier.fillMaxWidth().onPreviewKeyEvent { e ->
                when {
                    e.type != KeyEventType.KeyDown -> false
                    e.key == Key.Enter || e.key == Key.NumPadEnter -> { enter(); true }
                    // Retroceso con el campo vacío: el Android no lo notifica como cambio de texto.
                    e.key == Key.Backspace && field.text.isEmpty() -> { if (on) remote(ui, "key", "delete"); true }
                    else -> false
                }
            },
            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send, keyboardType = KeyboardType.Password, autoCorrect = false), visualTransformation = VisualTransformation.None,
            keyboardActions = KeyboardActions(onSend = { enter() }))
        KeyRow {
            KeyButton(tr("Intro ↵"), on, 1.4f) { remote(ui, "key", "return") }; KeyButton(tr("Borrar ⌫"), on, 1.4f) { remote(ui, "key", "delete") }
            KeyButton(tr("Tab ⇥"), on) { remote(ui, "key", "tab") }; KeyButton("Esc", on) { remote(ui, "key", "escape") }
        }
        KeyRow {
            KeyButton("←", on) { remote(ui, "key", "left") }; KeyButton("↑", on) { remote(ui, "key", "up") }
            KeyButton("↓", on) { remote(ui, "key", "down") }; KeyButton("→", on) { remote(ui, "key", "right") }
        }
        val edit: List<@Composable RowScope.() -> Unit> = listOf(
            { KeyButton(tr("Copiar"), on) { remote(ui, "key", "c", listOf("cmd")) } }, { KeyButton(tr("Pegar"), on) { remote(ui, "key", "v", listOf("cmd")) } },
            { KeyButton(tr("Deshacer"), on) { remote(ui, "key", "z", listOf("cmd")) } }, { KeyButton(tr("Todo"), on) { remote(ui, "key", "a", listOf("cmd")) } },
            { KeyButton(tr("Guardar"), on) { remote(ui, "key", "s", listOf("cmd")) } }, { KeyButton("Spotlight", on) { remote(ui, "key", "space", listOf("cmd")) } },
        )
        edit.chunked(if (isPortrait()) 3 else 6).forEach { row -> KeyRow { row.forEach { it() } } }
    }
}

@Composable
private fun SlidesMode(ui: Ui, on: Boolean) {
    if (isPortrait()) Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth().weight(2f)) { KeyButton(tr("Siguiente  ▶"), on, 1f) { remote(ui, "key", "right") } }
        Row(Modifier.fillMaxWidth().weight(1.2f)) { KeyButton(tr("◀  Anterior"), on, 1f) { remote(ui, "key", "left") } }
        Row(Modifier.fillMaxWidth().weight(0.7f), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            KeyButton(tr("Esc\nsalir"), on) { remote(ui, "key", "escape") }
            KeyButton(tr("Barra\nespaciadora"), on) { remote(ui, "key", "space") }
        }
    } else Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        KeyButton(tr("◀  Anterior"), on, 1f) { remote(ui, "key", "left") }
        KeyButton(tr("Siguiente  ▶"), on, 1.8f) { remote(ui, "key", "right") }
        Column(Modifier.weight(0.55f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            KeyRow { KeyButton(tr("Esc\nsalir"), on) { remote(ui, "key", "escape") } }
            KeyRow { KeyButton(tr("Barra\nespaciadora"), on) { remote(ui, "key", "space") } }
        }
    }
}

// MARK: Avisos

@Composable
fun NoticesPage(ui: Ui) {
    val notices = ui.snap?.notices.orEmpty()
    var revealed by remember { mutableStateOf(setOf<String>()) }
    val mac: @Composable (Modifier) -> Unit = { mod ->
        Panel(mod, pad = 12.dp) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Ico.LAPTOP, C.cyan, 18.dp); Spacer(Modifier.width(6.dp)); Label(tr("Avisos del Mac"), C.text); Spacer(Modifier.weight(1f))
                Text(tr("Experimental"), color = C.text3, fontSize = 11.sp)
                if (notices.isNotEmpty() && !ui.stale) Text(tr("Quitar todos"), color = C.cyan, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { ui.send(ClientCommand("dismiss", op = "notices")) }.padding(start = 12.dp, top = 4.dp, bottom = 4.dp))
            }
            val message = when {
                ui.snap?.noticesStatus == null -> tr("Sin datos del Mac.")
                ui.snap.noticesStatus == "off" -> tr("Actívalos en el Mac: menú NCI Dock › Integraciones › «Avisos del Mac en el dock».")
                ui.snap.noticesStatus == "denied" -> tr("Falta el permiso de Accesibilidad en el Mac.")
                notices.isEmpty() -> tr("Aún no ha aparecido ningún aviso. Solo se captan los emergentes visibles; con un modo de concentración activo no llegan.")
                else -> null
            }
            if (message != null) Text(message, color = C.text2, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
            else Column(Modifier.verticalScroll(rememberScrollState()).padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                notices.forEach { n ->
                    val show = ui.settings.showNotifContent || n.id in revealed
                    Column(Modifier.fillMaxWidth().heightIn(min = 52.dp).clip(RoundedCornerShape(13.dp)).background(C.surface2)
                        .clickable { revealed = if (n.id in revealed) revealed - n.id else revealed + n.id }.padding(horizontal = 10.dp, vertical = 6.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(n.app.ifBlank { "Mac" }, color = C.text2, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f))
                            Text(ago(n.at, ui.conn.clockOffsetSec), color = C.text3, fontSize = 11.sp)
                            if (!ui.stale) {
                                Spacer(Modifier.width(8.dp))
                                DismissButton { ui.send(ClientCommand("dismiss", op = "notice", actionId = n.id)) }
                            }
                        }
                        Text(if (show) n.title else tr("Nuevo aviso · toca para ver"), color = C.text, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        if (show && n.body.isNotBlank()) Text(n.body, color = C.text3, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
    if (isPortrait()) Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        mac(Modifier.fillMaxWidth().weight(0.6f))
        NotifWidget(ui, Modifier.fillMaxWidth().weight(0.4f), 4)
    } else Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        mac(Modifier.weight(0.58f).fillMaxHeight())
        NotifWidget(ui, Modifier.weight(0.42f).fillMaxHeight(), 5)
    }
}
