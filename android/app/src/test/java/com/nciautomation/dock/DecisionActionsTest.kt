package com.nciautomation.dock

import com.nciautomation.dock.net.OpenTarget
import com.nciautomation.dock.net.PendingRequest
import com.nciautomation.dock.net.QuestionOption
import com.nciautomation.dock.net.QuestionSpec
import com.nciautomation.dock.notif.DecisionActions
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DecisionActionsTest {
    private fun req(kind: String = "permission", decide: Boolean = true, partial: Boolean = false, q: List<QuestionSpec>? = null) = PendingRequest(
        id = "r1", agent = "claude", sessionKey = "k", sessionId = "s", project = "p", kind = kind, title = "t", summary = "Bash: ls",
        createdAt = 0.0, status = "pending", canDecideFromDock = decide, openTarget = OpenTarget("app", "Abrir Claude"), questions = q, partial = partial)
    private fun vals(r: PendingRequest) = DecisionActions.specs(r).map { it.action to it.value }

    @Test fun permisoOfreceRechazarPermitirYAbrir() {
        assertEquals(listOf(DecisionActions.A_DECIDE to "deny", DecisionActions.A_DECIDE to "allow", null to null), vals(req()))
        assertTrue(DecisionActions.specs(req()).first { it.value == "allow" }.auth)   // permitir pide desbloquear
        assertFalse(DecisionActions.specs(req()).first { it.value == "deny" }.auth)
    }

    @Test fun accionLargaNuncaSeApruebaDesdeElAviso() {
        assertEquals(listOf(DecisionActions.A_DECIDE to "deny", null to null), vals(req(partial = true)))
    }

    @Test fun sinPosibilidadDeDecidirSoloAbre() {
        assertEquals(listOf(null to null), vals(req(decide = false)))
    }

    @Test fun preguntaSimpleOfreceSusOpciones() {
        val q = QuestionSpec("¿Seguimos?", options = listOf(QuestionOption("Sí"), QuestionOption("No"), QuestionOption("Luego")))
        assertEquals(listOf(DecisionActions.A_ANSWER to "Sí", DecisionActions.A_ANSWER to "No", null to null), vals(req("question", q = listOf(q))))
    }

    @Test fun preguntaMultipleOMultiSeleccionSoloAbre() {
        val a = QuestionSpec("a", options = listOf(QuestionOption("x")))
        assertEquals(listOf(null to null), vals(req("question", q = listOf(a, a))))
        assertEquals(listOf(null to null), vals(req("question", q = listOf(a.copy(multiSelect = true)))))
    }
}
