package com.nciautomation.dock

import com.nciautomation.dock.data.Alerts
import com.nciautomation.dock.net.AgentSession
import com.nciautomation.dock.net.ProviderUsage
import com.nciautomation.dock.net.UsageWindow
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AlertsTest {
    @Test fun bateriaAvisaUnaVezPorDescarga() {
        fun m(p: Int, ac: Boolean = false, age: Double = 0.0) = com.nciautomation.dock.net.MacMetrics(readAt = now - age, batteryPercent = p, charging = ac, onAC = ac, cpuPercent = 0.0, memoryPressure = "normal", memoryUsedPercent = 0.0)
        assertEquals(null to false, Alerts.lowBattery(m(21), false, now))
        assertEquals(20 to true, Alerts.lowBattery(m(20), false, now))
        assertEquals(null to true, Alerts.lowBattery(m(18), true, now))
        assertEquals(null to true, Alerts.lowBattery(m(22), true, now))   // sin rearmar con pequeñas subidas
        assertEquals(null to false, Alerts.lowBattery(m(19, ac = true), true, now))
        assertEquals(null to false, Alerts.lowBattery(m(10, age = 900.0), false, now))
        assertEquals(null to false, Alerts.lowBattery(null, false, now))
    }

    private val now = 1_800_000_000.0
    private fun usage(p: Double, reset: Double? = now + 3600) = listOf(ProviderUsage("claude", listOf(UsageWindow("5 horas", p, reset)), now))

    @Test fun avisaUnaVezPorNivelYPeriodo() {
        val (a, s1) = Alerts.limits(usage(79.9), emptyMap(), now)
        assertTrue(a.isEmpty())
        val (b, s2) = Alerts.limits(usage(81.0), s1, now)
        assertEquals(listOf(80), b.map { it.level })
        assertTrue(Alerts.limits(usage(88.0, now + 3660), s2, now).first.isEmpty()) // la hora baila un minuto
        val (c, s3) = Alerts.limits(usage(96.0), s2, now)
        assertEquals(listOf(95), c.map { it.level })
        assertTrue(Alerts.limits(usage(99.0), s3, now).first.isEmpty())
        assertTrue(Alerts.limits(usage(85.0), s3, now).first.isEmpty())
    }

    @Test fun unPeriodoNuevoVuelveAAvisar() {
        val sent = Alerts.limits(usage(96.0), emptyMap(), now).second
        assertEquals(1, Alerts.limits(usage(82.0, now + 20_000), sent, now).first.size)
        val cleared = Alerts.limits(usage(3.0), sent, now).second
        assertTrue(cleared.isEmpty())
    }

    @Test fun saltarDirectoA95DaUnSoloAvisoYElDatoViejoNoAvisa() {
        assertEquals(listOf(95), Alerts.limits(usage(97.0), emptyMap(), now).first.map { it.level })
        assertTrue(Alerts.limits(usage(97.0, now - 10), emptyMap(), now).first.isEmpty())
    }

    private fun agent(len: Double?, done: Double?, state: String = "finished") =
        AgentSession("claude:a", "claude", "a", "p", state = state, lastActivity = now, doneAt = done, turnSec = len)

    @Test fun soloTurnosLargosRecienTerminadosYUnaVez() {
        val seen = mutableSetOf<String>()
        assertTrue(Alerts.finishedTurns(listOf(agent(50.0, now)), 180, now, seen).isEmpty())
        assertTrue(Alerts.finishedTurns(listOf(agent(900.0, now - 600)), 180, now, seen).isEmpty())
        assertTrue(Alerts.finishedTurns(listOf(agent(900.0, now, "working")), 180, now, seen).isEmpty())
        assertTrue(Alerts.finishedTurns(listOf(agent(900.0, now)), 0, now, seen).isEmpty())
        assertEquals(1, Alerts.finishedTurns(listOf(agent(900.0, now)), 180, now, seen).size)
        assertTrue(Alerts.finishedTurns(listOf(agent(900.0, now)), 180, now, seen).isEmpty())
    }

    @Test fun sesionTerminadaAvisaUnaVezSinImportarLaDuracion() {
        val seen = mutableSetOf<String>()
        assertTrue(Alerts.finishedNow(listOf(agent(5.0, now - 600)), now, seen).isEmpty())
        assertTrue(Alerts.finishedNow(listOf(agent(5.0, now, "working")), now, seen).isEmpty())
        assertEquals(1, Alerts.finishedNow(listOf(agent(null, now)), now, seen).size)
        assertTrue(Alerts.finishedNow(listOf(agent(null, now)), now, seen).isEmpty())
    }
}
