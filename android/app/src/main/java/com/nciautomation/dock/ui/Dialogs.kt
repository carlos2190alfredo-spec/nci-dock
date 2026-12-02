package com.nciautomation.dock.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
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
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Diálogos abiertos. Se dibujan dentro de la propia pantalla: sin ventanas aparte no reaparecen las barras de Android. */
object DialogStack {
    class Entry(val content: androidx.compose.runtime.State<@Composable () -> Unit>)
    val entries = mutableStateListOf<Entry>()
}

/** Debe colocarse una sola vez, por encima de todo lo demás. */
@Composable
fun DialogHost() {
    DialogStack.entries.forEach { e -> key(e) { e.content.value() } }
}

/**
 * Ventana de confirmación «Cristal»: panel de vidrio con filo de luz, título grande y botones en píldora.
 * Misma firma que AlertDialog para usarla en todas las confirmaciones del dock.
 */
@Composable
fun DockDialog(
    onDismissRequest: () -> Unit,
    containerColor: Color = C.surface,
    title: (@Composable () -> Unit)? = null,
    text: (@Composable () -> Unit)? = null,
    confirmButton: @Composable () -> Unit = {},
    dismissButton: (@Composable () -> Unit)? = null,
) {
    val body: @Composable () -> Unit = { DialogCard(onDismissRequest, containerColor, title, text, confirmButton, dismissButton) }
    val latest = rememberUpdatedState(body)
    DisposableEffect(Unit) {
        val entry = DialogStack.Entry(latest)
        DialogStack.entries.add(entry)
        onDispose { DialogStack.entries.remove(entry) }
    }
}

@Composable
private fun DialogCard(
    onDismissRequest: () -> Unit, containerColor: Color, title: (@Composable () -> Unit)?, text: (@Composable () -> Unit)?,
    confirmButton: @Composable () -> Unit, dismissButton: (@Composable () -> Unit)?,
) {
    BackHandler(onBack = onDismissRequest)
    Box(Modifier.fillMaxSize().background(Color(0xB8000000))
        .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }, onClick = onDismissRequest)
        .windowInsetsPadding(WindowInsets.displayCutout).imePadding().padding(horizontal = 18.dp, vertical = 8.dp), contentAlignment = Alignment.Center) {
        val shape = RoundedCornerShape(26.dp)
        Column(
            Modifier.widthIn(max = 600.dp).fillMaxWidth().clip(shape).background(containerColor)
                .background(Brush.linearGradient(listOf(C.cyan.copy(alpha = 0.14f), Color(0x08FFFFFF), Color.Transparent)))
                .border(1.dp, Brush.verticalGradient(listOf(Color(0x66FFFFFF), Color(0x1AFFFFFF))), shape)
                .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) {}
                .padding(horizontal = 18.dp, vertical = 11.dp),
        ) {
            title?.let { slot ->
                CompositionLocalProvider(LocalTextStyle provides TextStyle(fontFamily = Manrope, fontSize = 19.sp, fontWeight = FontWeight.ExtraBold, color = C.text)) { slot() }
                Spacer(Modifier.height(5.dp))
            }
            text?.let { slot ->
                Box(Modifier.weight(1f, fill = false)) {
                    CompositionLocalProvider(LocalTextStyle provides TextStyle(fontFamily = Manrope, fontSize = 15.sp, color = C.text2)) { slot() }
                }
            }
            Row(Modifier.fillMaxWidth().padding(top = 9.dp), horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End)) {
                dismissButton?.invoke()
                confirmButton()
            }
        }
    }
}

/** Botón en píldora para las ventanas del dock (48 dp de alto como mínimo). */
@Composable
fun DialogButton(onClick: () -> Unit, modifier: Modifier = Modifier, enabled: Boolean = true, content: @Composable () -> Unit) {
    Box(
        modifier.heightIn(min = 48.dp).widthIn(min = 108.dp).clip(RoundedCornerShape(24.dp)).background(if (enabled) Color(0x1FFFFFFF) else Color(0x0DFFFFFF))
            .border(1.dp, C.line, RoundedCornerShape(24.dp)).clickable(enabled = enabled, onClick = onClick).padding(horizontal = 20.dp, vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) { CompositionLocalProvider(LocalTextStyle provides TextStyle(fontFamily = Manrope, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, color = C.text)) { content() } }
}

/** Acciones graves: hay que mantener pulsado; soltar antes cancela. La barra muestra el avance. */
@Composable
fun HoldButton(text: String, color: Color, modifier: Modifier = Modifier, enabled: Boolean = true, millis: Int = 1400, onConfirm: () -> Unit) {
    var progress by remember { mutableFloatStateOf(0f) }
    val haptic = LocalHapticFeedback.current
    val scope = rememberCoroutineScope()
    val action by rememberUpdatedState(onConfirm)
    val shape = RoundedCornerShape(18.dp)
    Box(
        modifier.heightIn(min = 56.dp).clip(shape).background(color.copy(alpha = if (enabled) 0.16f else 0.06f)).border(1.dp, color.copy(alpha = 0.55f), shape)
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                detectTapGestures(onPress = {
                    val job = scope.launch {
                        val steps = 40
                        for (i in 1..steps) { delay((millis / steps).toLong()); progress = i / steps.toFloat() }
                        haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                        progress = 0f
                        action()
                    }
                    tryAwaitRelease()
                    job.cancel(); progress = 0f
                })
            },
        contentAlignment = Alignment.Center,
    ) {
        if (progress > 0f) Box(Modifier.matchParentSize(), contentAlignment = Alignment.CenterStart) {
            Box(Modifier.fillMaxWidth(progress).fillMaxHeight().background(color.copy(alpha = 0.45f)))
        }
        Text(text, color = if (enabled) C.text else C.text3, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold, maxLines = 2,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center, modifier = Modifier.padding(8.dp))
    }
}
