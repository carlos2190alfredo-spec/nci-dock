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
    private fun req(kind: String = "permission", decide: Boolean = true, partial: Boolean = false, q: List<QuestionSpec>? = null,
                    tool: String? = "Bash", summary: String = "ls -la", full: String = "Comando:\nls -la") = PendingRequest(
        id = "r1", agent = "claude", sessionKey = "k", sessionId = "s", project = "p", kind = kind, title = "t", summary = summary, toolName = tool, fullAction = full,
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

    @Test fun comandoRecortadoNoSeApruebaDesdeElAviso() {
        val largo = "echo " + "a".repeat(160)  // el Mac lo recorta a 160: el final (lo peligroso) no se ve
        assertEquals(listOf(DecisionActions.A_DECIDE to "deny", null to null), vals(req(summary = largo.take(160), full = "Comando:\n$largo")))
    }

    @Test fun comandoConSaltosDeLineaNoSeApruebaDesdeElAviso() {
        // En un widget estrecho las líneas en blanco empujan lo peligroso fuera de la vista.
        val c = "echo ok\n\n\nrm -rf ~"
        assertEquals(listOf(DecisionActions.A_DECIDE to "deny", null to null), vals(req(summary = c, full = "Comando:\n$c")))
    }

    @Test fun herramientaSinTextoLiteralNoSeApruebaDesdeElAviso() {
        // Editar un archivo: el aviso solo diría el nombre; el contenido se ve en el dock.
        assertEquals(listOf(DecisionActions.A_DECIDE to "deny", null to null), vals(req(tool = "Write", summary = "notas.md", full = "Write\n/x/notas.md\n\n{...}")))
        assertEquals(listOf(DecisionActions.A_DECIDE to "deny", null to null), vals(req(tool = null)))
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
