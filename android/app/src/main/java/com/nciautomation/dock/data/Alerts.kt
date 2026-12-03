package com.nciautomation.dock.data

import com.nciautomation.dock.net.AgentSession
import com.nciautomation.dock.net.MacMetrics
import com.nciautomation.dock.net.ProviderUsage
import kotlin.math.abs

data class LimitAlert(val provider: String, val window: String, val level: Int, val usedPercent: Int, val resetsAt: Double?)

/** Qué avisos tocan. Funciones puras: se prueban sin teléfono. */
object Alerts {
    val LEVELS = listOf(95, 80)

    /**
     * Un aviso por ventana y nivel en cada periodo. [sent] recuerda «nivel:horaDeReinicio» por ventana y se
     * devuelve actualizado. La hora de reinicio puede variar unos minutos entre lecturas, de ahí el margen.
     */
    fun limits(usage: List<ProviderUsage>, sent: Map<String, String>, macNow: Double): Pair<List<LimitAlert>, Map<String, String>> {
        val out = mutableListOf<LimitAlert>()
        val state = sent.toMutableMap()
        usage.forEach { u ->
            u.windows.forEach { w ->
                // Una lectura cuya ventana ya se reinició es un dato viejo: no avisa.
                if (w.resetsAt != null && w.resetsAt <= macNow) return@forEach
                val id = "${u.provider}|${w.label}"
                val level = LEVELS.firstOrNull { w.usedPercent >= it }
                if (level == null) {
                    if (w.usedPercent < 75) state.remove(id)
                    return@forEach
                }
                val parts = state[id]?.split(":")
                val sentLevel = parts?.getOrNull(0)?.toIntOrNull()
                val sentReset = parts?.getOrNull(1)?.toDoubleOrNull()
                val samePeriod = sentLevel != null && (w.resetsAt == null || sentReset == null || abs(w.resetsAt - sentReset) < 1800)
                if (!samePeriod || level > sentLevel!!) {
                    out.add(LimitAlert(u.provider, w.label, level, w.usedPercent.toInt(), w.resetsAt))
                    state[id] = "$level:${w.resetsAt ?: ""}"
                }
            }
        }
        return out to state
    }

    const val LOW_BATTERY = 20

    /**
     * Batería baja del Mac: avisa una vez por descarga. [sent] se devuelve actualizado y se rearma al conectar
     * el cargador o al recuperar carga. Una lectura de hace más de 5 minutos no cuenta.
     */
    fun lowBattery(m: MacMetrics?, sent: Boolean, macNow: Double): Pair<Int?, Boolean> {
        val percent = m?.batteryPercent ?: return null to sent
        if (macNow - m.readAt > 300) return null to sent
        if (m.onAC == true || m.charging == true || percent >= LOW_BATTERY + 5) return null to false
        if (percent <= LOW_BATTERY && !sent) return percent to true
        return null to sent
    }

    /** Sesiones que acaban de terminar (sea cual sea la duración del turno). [seen] evita repetir. */
    fun finishedNow(agents: List<AgentSession>, macNow: Double, seen: MutableSet<String>): List<AgentSession> =
        agents.filter { a ->
            val done = a.doneAt ?: return@filter false
            a.state == "finished" && macNow - done in -60.0..30.0 && seen.add("${a.key}|$done")
        }

    /** Turnos largos recién terminados. [seen] evita repetir el aviso. */
    fun finishedTurns(agents: List<AgentSession>, minSeconds: Int, macNow: Double, seen: MutableSet<String>): List<AgentSession> {
        if (minSeconds <= 0) return emptyList()
        return agents.filter { a ->
            val done = a.doneAt ?: return@filter false
            val length = a.turnSec ?: return@filter false
            a.state == "finished" && length >= minSeconds && macNow - done in -60.0..180.0 && seen.add("${a.key}|$done")
        }
    }
}
