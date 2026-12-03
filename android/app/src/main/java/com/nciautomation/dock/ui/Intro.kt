package com.nciautomation.dock.ui

import android.content.Context
import android.provider.Settings
import androidx.compose.animation.core.CubicBezierEasing
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nciautomation.dock.R

/**
 * Entrada de la app: el símbolo aparece con un pulso de luz, un destello lo recorre, la marca se asienta y el
 * tablero sube detrás mientras el velo se disuelve. Dura [INTRO_MS] (3,65 s), no bloquea los toques y no se muestra si
 * el sistema tiene las animaciones desactivadas.
 */
const val INTRO_MS = 3650

/** Las animaciones del sistema están activas (Ajustes › Opciones de desarrollador o Accesibilidad › Quitar animaciones). */
fun motionEnabled(ctx: Context): Boolean =
    Settings.Global.getFloat(ctx.contentResolver, Settings.Global.ANIMATOR_DURATION_SCALE, 1f) > 0f

private val Back = CubicBezierEasing(0.34f, 1.45f, 0.64f, 1f)

/** Tramo [a, b] de la línea de tiempo, de 0 a 1. */
private fun seg(t: Float, a: Float, b: Float) = ((t - a) / (b - a)).coerceIn(0f, 1f)

/** Cuánto se ve ya el tablero (0 = oculto tras el velo, 1 = entero). */
fun introReveal(t: Float): Float = FastOutSlowInEasing.transform(seg(t, 0.60f, 1f))

@Composable
fun IntroOverlay(t: Float) {
    val reveal = introReveal(t)
    val accent = C.cyan
    Box(Modifier.fillMaxSize().background(C.bg.copy(alpha = 1f - reveal)), contentAlignment = Alignment.Center) {
        // Pulsos de luz que salen del símbolo.
        Canvas(Modifier.fillMaxSize()) {
            val c = Offset(size.width / 2, size.height / 2 - 18.dp.toPx())
            val glowIn = seg(t, 0f, 0.35f) * (1f - reveal)
            drawCircle(Brush.radialGradient(listOf(accent.copy(alpha = 0.32f * glowIn), Color.Transparent), c, 170.dp.toPx()), 170.dp.toPx(), c)
            for ((delay, alpha) in listOf(0.10f to 0.55f, 0.20f to 0.35f)) {
                val k = seg(t, delay, delay + 0.48f)
                if (k <= 0f || k >= 1f) continue
                val r = 34.dp.toPx() + FastOutSlowInEasing.transform(k) * 190.dp.toPx()
                drawCircle(accent.copy(alpha = alpha * (1f - k)), r, c, style = Stroke((2.4f - 1.6f * k).dp.toPx()))
            }
        }
        val group = seg(t, 0f, 0.34f)
        Column(
            Modifier.graphicsLayer {
                val exit = reveal
                val s = (0.72f + 0.28f * Back.transform(group)) * (1f + 0.08f * exit)
                scaleX = s; scaleY = s
                alpha = group.coerceAtMost(1f) * (1f - exit)
            },
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            // Destello diagonal que recorre el símbolo (solo sobre sus píxeles).
            val shine = seg(t, 0.22f, 0.58f)
            Image(
                painterResource(R.drawable.nci_symbol), contentDescription = null,
                modifier = Modifier.size(width = 86.dp, height = 74.dp)
                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                    .drawWithContent {
                        drawContent()
                        if (shine > 0f && shine < 1f) {
                            val x = -size.width + shine * size.width * 3f
                            drawRect(
                                Brush.linearGradient(listOf(Color.Transparent, Color.White.copy(alpha = 0.75f), Color.Transparent),
                                    start = Offset(x, 0f), end = Offset(x + size.width * 0.55f, size.height)),
                                blendMode = BlendMode.SrcAtop,
                            )
                        }
                    },
            )
            Spacer(Modifier.height(18.dp))
            val word = seg(t, 0.26f, 0.56f)
            Text(
                "NCI Dock", color = C.text, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold,
                letterSpacing = (9f - 6f * FastOutSlowInEasing.transform(word)).sp,
                modifier = Modifier.graphicsLayer { alpha = word; translationY = (1f - FastOutSlowInEasing.transform(word)) * 10.dp.toPx() },
            )
            Spacer(Modifier.height(10.dp))
            val line = FastOutSlowInEasing.transform(seg(t, 0.38f, 0.64f))
            Box(Modifier.width(64.dp * line).height(2.dp).background(Brush.horizontalGradient(listOf(Color.Transparent, accent, Color.Transparent))))
        }
    }
}
