@file:OptIn(androidx.compose.ui.text.ExperimentalTextApi::class)

package com.nciautomation.dock.ui

import androidx.compose.ui.draw.clip
import com.nciautomation.dock.data.trMark
import com.nciautomation.dock.data.tr
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontVariation
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nciautomation.dock.R

/** Dirección «Prisma» (evolución de Cristal). Un tema define fondo, aurora y acento; ámbar y rojo conservan su significado. */
data class Palette(
    val id: String, val name: String, val accent: Color, val bg: Color, val aurora: List<Color>,
    val text: Color = Color(0xFFF4F6FF), val text2: Color = Color(0xFFB9BED3), val text3: Color = Color(0xFF8A90A8),
    val solid: Color = Color(0xFF171A2A),
)

object Palettes {
    val all = listOf(
        Palette("hielo", trMark("Hielo"), Color(0xFF8FD8FF), Color(0xFF07080F), listOf(Color(0x8030C4D6), Color(0x8C6C56E8), Color(0x52D052A0))),
        Palette("violeta", trMark("Violeta"), Color(0xFFC3B2FF), Color(0xFF0A0812), listOf(Color(0x857C4DE8), Color(0x7AB14BD0), Color(0x543C5BE0))),
        Palette("menta", trMark("Menta"), Color(0xFF8EF0C8), Color(0xFF050D0C), listOf(Color(0x7A20B58A), Color(0x6B2878C8), Color(0x478AD05A))),
        Palette("rosa", trMark("Rosa"), Color(0xFFFFADD0), Color(0xFF0E0710), listOf(Color(0x7AD84E92), Color(0x6B704BE0), Color(0x4AE88A50))),
    )
    /** Noche cálida: casi sin azul, para trabajar tarde. */
    val night = Palette("noche", trMark("Noche cálida"), Color(0xFFFFBE8F), Color(0xFF0A0604), listOf(Color(0x4DB4531E), Color(0x3D803010), Color(0x369A6A20)),
        text = Color(0xFFF3E2D0), text2 = Color(0xFFC2AA95), text3 = Color(0xFF93806F), solid = Color(0xFF1D1510))
    fun byId(id: String) = all.firstOrNull { it.id == id } ?: all[0]
}

var activePalette by mutableStateOf(Palettes.all[0])

object C {
    val bg get() = activePalette.bg
    val text get() = activePalette.text
    val text2 get() = activePalette.text2
    val text3 get() = activePalette.text3
    /** Acento del tema. */
    val cyan get() = activePalette.accent
    val cyanDim get() = activePalette.accent.copy(alpha = 0.18f)
    val surface get() = activePalette.solid
    val surface2 = Color(0x17FFFFFF)
    val well = Color(0x8C06080F)
    val line = Color(0x24FFFFFF)
    val amber = Color(0xFFFFC66E)
    val amberDim = Color(0x2BFFC66E)
    val red = Color(0xFFFF9494)
    val redDim = Color(0xFF3B1C22)
    val green = Color(0xFF8EF0C8)
    val onSolid = Color(0xFF10142A)
    /** Acento aclarado: parte alta de los degradados de selección. */
    val accentHi get() = lerp(activePalette.accent, Color.White, 0.38f)
}

private fun manrope(w: Int) = Font(R.font.manrope, weight = FontWeight(w), variationSettings = FontVariation.Settings(FontVariation.weight(w)))
val Manrope = FontFamily(manrope(200), manrope(300), manrope(400), manrope(500), manrope(600), manrope(700), manrope(800))
val Mono = FontFamily.Monospace
/** Cifras de ancho fijo. Incluye la familia porque `style =` sustituye al estilo heredado. */
val Tabular = TextStyle(fontFamily = Manrope, fontFeatureSettings = "tnum")

@Composable
fun DockTheme(content: @Composable () -> Unit) {
    val base = Typography()
    val type = Typography(
        bodyLarge = base.bodyLarge.copy(fontFamily = Manrope), bodyMedium = base.bodyMedium.copy(fontFamily = Manrope),
        bodySmall = base.bodySmall.copy(fontFamily = Manrope), labelLarge = base.labelLarge.copy(fontFamily = Manrope),
        titleLarge = base.titleLarge.copy(fontFamily = Manrope), headlineSmall = base.headlineSmall.copy(fontFamily = Manrope),
        titleMedium = base.titleMedium.copy(fontFamily = Manrope), labelMedium = base.labelMedium.copy(fontFamily = Manrope),
    )
    MaterialTheme(
        colorScheme = darkColorScheme(
            background = C.bg, surface = C.surface, primary = C.cyan, onPrimary = C.onSolid, secondary = C.amber, error = C.red,
            onBackground = C.text, onSurface = C.text, surfaceVariant = C.surface, outline = C.line, onSurfaceVariant = C.text2,
        ),
        typography = type,
    ) {
        CompositionLocalProvider(LocalTextStyle provides TextStyle(fontFamily = Manrope, color = C.text), content = content)
    }
}

/** Fondo de aurora estático: tres degradados radiales cacheados y un velo inferior. Sin desenfoque ni animación. */
fun Modifier.aurora(): Modifier = drawWithCache {
    val p = activePalette
    val spots = listOf(
        Triple(Offset(size.width * 0.08f, -size.height * 0.05f), size.width * 0.46f, p.aurora[0]),
        Triple(Offset(size.width * 0.93f, size.height * 0.05f), size.width * 0.52f, p.aurora[1]),
        Triple(Offset(size.width * 0.62f, size.height * 1.18f), size.width * 0.48f, p.aurora[2]),
    ).map { (c, r, color) -> Brush.radialGradient(listOf(color, Color.Transparent), center = c, radius = r) }
    // Velo inferior: más contraste para la barra de páginas sin oscurecer los paneles.
    val veil = Brush.verticalGradient(listOf(Color.Transparent, p.bg.copy(alpha = 0.55f)), startY = size.height * 0.62f, endY = size.height)
    onDrawBehind {
        drawRect(p.bg)
        spots.forEach { drawRect(it) }
        drawRect(veil)
    }
}

/**
 * Halo alrededor de una forma redondeada: anillos concéntricos que se desvanecen hacia fuera. Imita el desenfoque
 * sin `RenderEffect` (que el Redmi 9C, Android 10, no tiene) y sin capas extra.
 */
fun Modifier.glow(color: Color, corner: Dp, spread: Dp = 9.dp, strength: Float = 1f): Modifier = drawBehind {
    val steps = 6
    val stepPx = spread.toPx() / steps
    for (i in 1..steps) {
        val grow = stepPx * i
        val a = 0.16f * strength * (1f - i / (steps + 1f)) * (1f - i / (steps + 1f))
        drawRoundRect(
            color.copy(alpha = a), topLeft = Offset(-grow, -grow), size = Size(size.width + grow * 2, size.height + grow * 2),
            cornerRadius = CornerRadius(corner.toPx() + grow), style = Stroke(stepPx * 1.15f),
        )
    }
}

/** Filo especular: una línea de luz en el borde superior que se apaga hacia los lados. */
fun Modifier.specular(tint: Color = Color.White, alpha: Float = 0.62f): Modifier = drawWithCache {
    val line = Brush.horizontalGradient(listOf(Color.Transparent, tint.copy(alpha = alpha), Color.Transparent), startX = size.width * 0.14f, endX = size.width * 0.86f)
    onDrawWithContent {
        drawContent()
        drawLine(line, Offset(size.width * 0.14f, 0.6f), Offset(size.width * 0.86f, 0.6f), strokeWidth = 1.2f)
    }
}

/** Escala breve al pulsar: confirma el toque antes de que llegue la respuesta del Mac. */
fun Modifier.pressScale(source: MutableInteractionSource, pressed: Float = 0.955f): Modifier = composed {
    val down by source.collectIsPressedAsState()
    val s by animateFloatAsState(if (down) pressed else 1f, spring(dampingRatio = 0.55f, stiffness = 900f), label = "press")
    graphicsLayer { scaleX = s; scaleY = s }
}

private val GlassShape = RoundedCornerShape(22.dp)

/** Panel «de cristal»: degradado translúcido en tres tramos, filo de luz superior y, con acento, halo del color. */
@Composable
fun Panel(modifier: Modifier = Modifier, accent: Color? = null, pad: Dp = 12.dp, content: @Composable ColumnScope.() -> Unit) {
    val fill = if (accent != null) Brush.linearGradient(listOf(accent.copy(alpha = 0.20f), Color(0x0BFFFFFF), Color(0x12FFFFFF)))
    else Brush.linearGradient(listOf(Color(0x21FFFFFF), Color(0x09FFFFFF), Color(0x11FFFFFF)))
    val edge = if (accent != null) Brush.verticalGradient(listOf(accent.copy(alpha = 0.80f), accent.copy(alpha = 0.32f)))
    else Brush.verticalGradient(listOf(Color(0x33FFFFFF), Color(0x12FFFFFF)))
    Column(
        modifier.then(if (accent != null) Modifier.glow(accent, 22.dp) else Modifier)
            .background(fill, GlassShape).border(1.dp, edge, GlassShape).specular(accent ?: Color.White, if (accent != null) 0.85f else 0.55f)
            .padding(pad),
        content = content,
    )
}

@Composable
fun Label(text: String, color: Color = C.text2) =
    Text(text, color = color, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)

@Composable
fun Dot(color: Color, size: Dp = 10.dp) = Box(Modifier.size(size).background(color, CircleShape))

/** Estado con color + icono textual + texto (nunca solo color). */
@Composable
fun StatusPill(text: String, color: Color, icon: String, modifier: Modifier = Modifier) {
    Row(
        modifier.background(color.copy(alpha = 0.14f), RoundedCornerShape(50)).border(1.dp, color.copy(alpha = 0.28f), RoundedCornerShape(50))
            .padding(horizontal = 10.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(icon, color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        Text(text, color = color, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

private val ButtonShape = RoundedCornerShape(15.dp)

/** Acción principal: degradado vertical del color (más claro arriba), sombra de luz y escala al pulsar. */
@Composable
fun PrimaryButton(text: String, modifier: Modifier = Modifier, color: Color = C.text, enabled: Boolean = true, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    val fill = if (enabled) Brush.verticalGradient(listOf(lerp(color, Color.White, 0.22f), color)) else SolidColor(C.surface2)
    Box(
        modifier.pressScale(src).defaultMinSize(minWidth = 48.dp, minHeight = 48.dp)
            .then(if (enabled) Modifier.glow(color, 15.dp, spread = 7.dp, strength = 0.8f) else Modifier)
            .clip(ButtonShape).background(fill)
            .clickable(src, LocalIndication.current, enabled = enabled, role = Role.Button, onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, maxLines = 1, color = if (enabled) C.onSolid else C.text3) }
}

@Composable
fun SecondaryButton(text: String, modifier: Modifier = Modifier, color: Color = C.text, compact: Boolean = false, onClick: () -> Unit) {
    val src = remember { MutableInteractionSource() }
    Box(
        modifier.pressScale(src).defaultMinSize(minWidth = 48.dp, minHeight = 48.dp).clip(ButtonShape)
            .background(Brush.verticalGradient(listOf(Color(0x1FFFFFFF), Color(0x0DFFFFFF))))
            .border(1.dp, Brush.verticalGradient(listOf(Color(0x33FFFFFF), Color(0x14FFFFFF))), ButtonShape)
            .clickable(src, LocalIndication.current, role = Role.Button, onClick = onClick).padding(horizontal = if (compact) 6.dp else 16.dp, vertical = 8.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = color, fontSize = if (compact) 15.sp else 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis) }
}

@Composable
fun AgentBadge(agent: String) {
    val (name, color) = when (agent) { "claude" -> "CLAUDE" to Color(0xFFFFC3A3); "chatgpt" -> "CHATGPT" to Color(0xFFA8E6CF); else -> "CODEX" to Color(0xFFC9D2FF) }
    Text(
        name, color = color, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.8.sp,
        modifier = Modifier.background(C.surface2, RoundedCornerShape(8.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

fun ago(epochSec: Double, offsetSec: Double): String {
    val nowServer = System.currentTimeMillis() / 1000.0 + offsetSec
    val d = (nowServer - epochSec).coerceAtLeast(0.0)
    return when {
        d < 10 -> tr("ahora")
        d < 60 -> tr("hace {0} s", d.toInt())
        d < 3600 -> tr("hace {0} min", (d / 60).toInt())
        d < 86400 -> tr("hace {0} h", (d / 3600).toInt())
        else -> tr("hace {0} d", (d / 86400).toInt())
    }
}

data class StateStyle(val label: String, val color: Color, val icon: String)

fun agentState(s: String) = when (s) {
    "working" -> StateStyle(tr("Trabajando"), C.cyan, "▶")
    "waitingInput" -> StateStyle(tr("Esperando respuesta"), C.amber, "?")
    "permission" -> StateStyle(tr("Permiso solicitado"), C.amber, "!")
    "finished" -> StateStyle(tr("Finalizado"), C.text2, "✓")
    "disconnected" -> StateStyle(tr("Desconectado"), C.text3, "○")
    "recent" -> StateStyle(tr("Actividad reciente"), C.text2, "●")
    else -> StateStyle(tr("Estado desconocido"), C.text3, "·")
}
