package com.nciautomation.dock.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.clickable
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Fill
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** Iconos propios de NCI Dock en rejilla de 24: trazo de 1,8 o relleno. */
object Ico {
    const val MORE = "M5 10.5 A1.5 1.5 0 1 0 5 13.5 A1.5 1.5 0 1 0 5 10.5 Z M12 10.5 A1.5 1.5 0 1 0 12 13.5 A1.5 1.5 0 1 0 12 10.5 Z M19 10.5 A1.5 1.5 0 1 0 19 13.5 A1.5 1.5 0 1 0 19 10.5 Z"
    const val HOME = "M3 11 L12 4 L21 11 V20 H15 V14 H9 V20 H3 Z"
    const val AGENTS = "M12 3 L14.5 9.5 L21 12 L14.5 14.5 L12 21 L9.5 14.5 L3 12 L9.5 9.5 Z"
    const val SYSTEM = "M3 12 H7 L10 19 L14 5 L17 12 H21"
    const val MEDIA = "M9 18 V6 L20 4 V16 M9 18 A3 3 0 1 1 3 18 A3 3 0 1 1 9 18 Z M20 16 A3 3 0 1 1 14 16 A3 3 0 1 1 20 16 Z"
    const val CONTROLS = "M4 4 H10 V10 H4 Z M14 4 H20 V10 H14 Z M4 14 H10 V20 H4 Z M14 14 H20 V20 H14 Z"
    const val FOCUS = "M12 7 V12 L15.5 14 M21 12 A9 9 0 1 1 3 12 A9 9 0 1 1 21 12 Z"
    const val SETTINGS = "M4 7 H11 M17 7 H20 M17 7 A3 3 0 1 1 11 7 A3 3 0 1 1 17 7 Z M4 17 H7 M13 17 H20 M13 17 A3 3 0 1 1 7 17 A3 3 0 1 1 13 17 Z"
    const val PREV = "M6 5 H8.5 V19 H6 Z M19 5 V19 L9.5 12 Z"
    const val NEXT = "M15.5 5 H18 V19 H15.5 Z M5 5 L14.5 12 L5 19 Z"
    const val PLAYPAUSE = "M4 5 L13 12 L4 19 Z M15 5 H17.5 V19 H15 Z M19.5 5 H22 V19 H19.5 Z"
    const val PLAY = "M7 5 L19 12 L7 19 Z"
    const val PAUSE = "M7 5 H10.5 V19 H7 Z M13.5 5 H17 V19 H13.5 Z"
    const val VOLUME = "M4 9 H8 L13 5 V19 L8 15 H4 Z M16.5 8.5 A5 5 0 0 1 16.5 15.5 M19 6 A8.500 8.500 0 0 1 19 18"
    const val MUTE = "M4 9 H8 L13 5 V19 L8 15 H4 Z M16 9.5 L21 14.5 M21 9.5 L16 14.5"
    const val MIC = "M9 6 A3 3 0 0 1 15 6 V11 A3 3 0 0 1 9 11 Z M5.5 11 A6.500 6.500 0 0 0 18.5 11 M12 17.5 V21"
    const val MIC_OFF = "M9 6 A3 3 0 0 1 15 6 V11 A3 3 0 0 1 9 11 Z M5.5 11 A6.500 6.500 0 0 0 18.5 11 M12 17.5 V21 M4 4 L20 20"
    const val LOCK = "M6 11 H18 V20 H6 Z M8.5 11 V8 A3.500 3.500 0 0 1 15.5 8 V11"
    const val APP = "M5 5 H19 V19 H5 Z M5 9 H19"
    const val SHORTCUT = "M13 3 L5 13.5 H11 L10 21 L19 10 H13 Z"
    const val PHONE = "M7 3 H17 V21 H7 Z M10.5 18 H13.5"
    const val POINTER = "M6 3 L19 14 H12.500 L9.500 20.500 Z"
    const val BELL = "M6 17 V11 A6 6 0 0 1 18 11 V17 L20 18.500 H4 Z M10 21 H14"
    const val LAPTOP = "M5 6 H19 V16 H5 Z M2.5 19 H21.5"
}

@Composable
fun Icon(path: String, color: Color, size: Dp = 22.dp, filled: Boolean = false, modifier: Modifier = Modifier) {
    val parsed = remember(path) { PathParser().parsePathString(path).toPath() }
    Canvas(modifier.size(size)) {
        val k = this.size.minDimension / 24f
        scale(k, k, pivot = Offset.Zero) {
            drawPath(parsed, color, style = if (filled) Fill else Stroke(width = 1.8f, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** Historial real (la lectura más reciente a la derecha). Con menos de dos puntos no dibuja nada. */
@Composable
fun Sparkline(values: List<Double>, color: Color, modifier: Modifier, max: Double? = null) {
    Canvas(modifier) {
        if (values.size < 2) return@Canvas
        val top = (max ?: (values.maxOrNull() ?: 1.0) * 1.15).coerceAtLeast(1.0)
        val step = size.width / (values.size - 1)
        val line = Path()
        values.forEachIndexed { i, v ->
            val x = i * step
            val y = size.height - (v.coerceIn(0.0, top) / top).toFloat() * size.height
            if (i == 0) line.moveTo(x, y) else line.lineTo(x, y)
        }
        val area = Path().apply { addPath(line); lineTo(size.width, size.height); lineTo(0f, size.height); close() }
        drawPath(area, Brush.verticalGradient(listOf(color.copy(alpha = 0.34f), Color.Transparent)))
        drawPath(line, color, style = Stroke(width = 2.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round))
    }
}

@Composable
fun Ring(fraction: Float, color: Color, size: Dp, stroke: Dp = 7.dp, modifier: Modifier = Modifier, content: @Composable () -> Unit = {}) {
    Box(modifier.size(size), contentAlignment = Alignment.Center) {
        Canvas(Modifier.size(size)) {
            val w = stroke.toPx()
            val s = Size(this.size.width - w, this.size.height - w)
            val o = Offset(w / 2, w / 2)
            drawArc(Color(0x1FFFFFFF), 0f, 360f, false, o, s, style = Stroke(w))
            drawArc(color, -90f, 360f * fraction.coerceIn(0f, 1f), false, o, s, style = Stroke(w, cap = StrokeCap.Round))
        }
        content()
    }
}

/** Barras verticales por núcleo. */
@Composable
fun CoreBars(values: List<Double>, color: Color, modifier: Modifier) {
    Canvas(modifier) {
        if (values.isEmpty()) return@Canvas
        val gap = 3.dp.toPx()
        val w = (size.width - gap * (values.size - 1)) / values.size
        values.forEachIndexed { i, v ->
            val x = i * (w + gap)
            drawRoundRect(Color(0x17FFFFFF), Offset(x, 0f), Size(w, size.height), CornerRadius(3.dp.toPx()))
            val h = (v / 100.0).toFloat().coerceIn(0.03f, 1f) * size.height
            drawRoundRect(if (v >= 85) C.amber else color, Offset(x, size.height - h), Size(w, h), CornerRadius(3.dp.toPx()))
        }
    }
}

/** Barra horizontal segmentada (fracciones de 0 a 1). */
@Composable
fun StackBar(parts: List<Pair<Float, Color>>, modifier: Modifier) {
    Canvas(modifier) {
        val r = CornerRadius(size.height / 2)
        drawRoundRect(Color(0x1FFFFFFF), cornerRadius = r)
        var x = 0f
        parts.forEach { (f, c) ->
            val w = (f.coerceIn(0f, 1f) * size.width).coerceAtMost(size.width - x)
            if (w > 0.5f) drawRect(c, Offset(x, 0f), Size(w, size.height))
            x += w
        }
    }
}

@Composable
fun RoundIconButton(path: String, size: Dp, solid: Boolean, enabled: Boolean = true, filled: Boolean = true, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val fg = when { !enabled -> C.text3; solid -> C.onSolid; else -> C.text }
    val bg: Brush = when {
        !enabled -> SolidColor(C.surface2)
        solid -> Brush.verticalGradient(listOf(Color.White, C.text))
        else -> Brush.verticalGradient(listOf(Color(0x24FFFFFF), Color(0x0FFFFFFF)))
    }
    Box(
        Modifier.pressScale(src, 0.92f).size(size).then(if (solid && enabled) Modifier.glow(Color.White, size / 2, spread = 8.dp, strength = 0.7f) else Modifier)
            .background(bg, CircleShape).then(if (!solid) Modifier.border(1.dp, Color(0x1FFFFFFF), CircleShape) else Modifier)
            .clip(CircleShape).clickable(src, LocalIndication.current, enabled = enabled, role = Role.Button, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) { Icon(path, fg, size * 0.42f, filled) }
}

fun Modifier.clickableCircle(enabled: Boolean, onClick: () -> Unit): Modifier =
    this.then(Modifier.clip(CircleShape).clickable(enabled = enabled, onClick = onClick))
