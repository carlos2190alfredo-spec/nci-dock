package com.nciautomation.dock

import com.nciautomation.dock.data.wholeAndRest
import com.nciautomation.dock.ui.ScrollPhysics
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.abs

class TrackpadTest {
    @Test fun gestoLentoNoTieneInercia() {
        assertTrue(ScrollPhysics.momentum(0f, 120f).isEmpty())
        assertTrue(ScrollPhysics.momentum(Float.NaN, 0f).isEmpty())
    }

    @Test fun laInerciaSigueLaDireccionYFrena() {
        val steps = ScrollPhysics.momentum(0f, -1200f)
        assertTrue(steps.size > 10)
        assertTrue(steps.all { it.second < 0f && it.first == 0f })
        // Cada paso es más corto que el anterior y la duración tiene tope.
        assertTrue(steps.zipWithNext().all { (a, b) -> abs(b.second) < abs(a.second) })
        assertTrue(steps.size * ScrollPhysics.FRAME_MS <= ScrollPhysics.MAX_MS)
    }

    @Test fun unGolpeBruscoTieneTopeDeRecorrido() {
        val total = ScrollPhysics.momentum(0f, 90_000f).sumOf { it.second.toDouble() }
        val capped = ScrollPhysics.momentum(0f, ScrollPhysics.MAX_V).sumOf { it.second.toDouble() }
        assertEquals(capped, total, 0.5)
    }

    @Test fun casiVerticalNoSeDesvia() {
        assertTrue(ScrollPhysics.momentum(200f, 1500f).all { it.first == 0f })
    }

    @Test fun lasFraccionesDePixelNoSePierden() {
        assertEquals(2.0 to 0.75, wholeAndRest(2.75))
        assertEquals(-1.0, wholeAndRest(-1.5).first, 0.0)
        assertEquals(-0.5, wholeAndRest(-1.5).second, 1e-9)
        // Muchos movimientos de 0,25 px suman píxeles enteros en lugar de quedarse en cero.
        var acc = 0.0; var sent = 0.0
        repeat(16) { acc += 0.25; val (w, r) = wholeAndRest(acc); sent += w; acc = r }
        assertEquals(4.0, sent, 0.0)
    }
}
