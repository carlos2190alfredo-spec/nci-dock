package com.nciautomation.dock.ui

import kotlin.math.abs
import kotlin.math.hypot

/**
 * Desplazamiento con dos dedos del trackpad remoto. Sin dependencias de Android para poder probarlo.
 *
 * El dedo arrastra el contenido (como en el trackpad del Mac con «desplazamiento natural» y en el propio teléfono):
 * deslizar hacia arriba baja por la página. Al soltar con velocidad, la página sigue un momento y frena sola.
 */
internal object ScrollPhysics {
    /** Píxeles del Mac por dp recorrido en el teléfono. */
    const val GAIN = 2.2f
    /** Cada fotograma de la inercia dura esto. */
    const val FRAME_MS = 16L
    /** Velocidad mínima (dp/s) para que haya inercia; por debajo el gesto se detiene donde se soltó. */
    const val MIN_START = 240f
    /** Velocidad (dp/s) a la que la inercia se da por terminada. */
    const val MIN_STOP = 28f
    /** Tope de velocidad (dp/s) para que un golpe brusco no lance la página al final. */
    const val MAX_V = 5000f
    /** Fracción de velocidad que queda tras cada fotograma de 16 ms. */
    const val DECAY = 0.94f
    /** Duración máxima de la inercia. */
    const val MAX_MS = 1500L

    /** Desplazamiento (dp) de cada fotograma de inercia a partir de la velocidad al soltar (dp/s). Vacío si no hay inercia. */
    fun momentum(vx: Float, vy: Float): List<Pair<Float, Float>> {
        var sx = vx; var sy = vy
        val speed = hypot(sx, sy)
        if (speed.isNaN() || speed < MIN_START) return emptyList()
        if (speed > MAX_V) { val k = MAX_V / speed; sx *= k; sy *= k }
        // Gesto casi vertical: se descarta la deriva horizontal para que la página no se desvíe.
        if (abs(sx) < abs(sy) * 0.35f) sx = 0f else if (abs(sy) < abs(sx) * 0.35f) sy = 0f
        val dt = FRAME_MS / 1000f
        val out = ArrayList<Pair<Float, Float>>()
        var t = 0L
        while (hypot(sx, sy) > MIN_STOP && t < MAX_MS) {
            out += (sx * dt) to (sy * dt)
            sx *= DECAY; sy *= DECAY
            t += FRAME_MS
        }
        return out
    }
}
