package com.nciautomation.dock.ui

import com.nciautomation.dock.data.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nciautomation.dock.net.ClientCommand
import com.nciautomation.dock.net.PendingRequest
import kotlinx.coroutines.delay

/** Solicitudes que abren la ventana: permisos y preguntas. «Esperando tu siguiente mensaje» no interrumpe. */
fun Ui.popupCandidates() = pending.filter { it.kind != "idle" }

/**
 * Ventana a pantalla completa para decidir o responder. Los toques se ignoran durante un instante al aparecer
 * para que un dedo que ya iba hacia otro botón no decida nada.
 */
@Composable
fun DecisionPopup(ui: Ui, r: PendingRequest, onLater: () -> Unit) {
    var settled by remember(r.id) { mutableStateOf(false) }
    LaunchedEffect(r.id) { delay(700); settled = true }
    val all = ui.popupCandidates()
    Box(
        Modifier.fillMaxSize().background(C.bg).aurora()
            .clickable(indication = null, interactionSource = remember { MutableInteractionSource() }) {}
            .windowInsetsPadding(WindowInsets.displayCutout).padding(10.dp),
    ) {
        val portrait = isPortrait()
        val main: @Composable (Modifier) -> Unit = { mod ->
            Box(mod) {
                if (r.kind == "question" && r.canDecideFromDock && !r.questions.isNullOrEmpty()) QuestionPanel(ui, r, settled)
                else DecisionPanel(r, all, ui.conn, ui.app, onSelect = { ui.act.popupSelected = it }, demo = ui.demo, enabled = settled,
                    allowBypass = ui.snap?.allowBypass == true, chooseMode = true)
            }
        }
        var session by remember(r.id) { mutableStateOf(false) }
        if (session) SessionSheet(ui, r.agent, ui.snap?.agents?.firstOrNull { it.key == r.sessionKey }) { session = false }
        val side: @Composable (Modifier) -> Unit = { m ->
            SecondaryButton(tr("Más tarde"), m, compact = true) { onLater() }
            SecondaryButton(tr("⚙ Sesión"), m, color = C.cyan, compact = true) { session = true }
        }
        val more: @Composable (Modifier) -> Unit = { m ->
            if (all.size > 1 && r.kind == "question" && r.canDecideFromDock) {
                val next = all[(all.indexOfFirst { it.id == r.id } + 1).mod(all.size)]
                SecondaryButton(tr("+{0} más ›", all.size - 1), m, color = C.amber, compact = true) { ui.act.popupSelected = next.id }
            }
        }
        if (portrait) Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            main(Modifier.fillMaxWidth().weight(1f))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val each = Modifier.weight(1f).heightIn(min = 56.dp)
                side(each); more(each)
            }
        } else Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            main(Modifier.weight(1f))
            Column(Modifier.width(96.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                val each = Modifier.fillMaxWidth().heightIn(min = 56.dp)
                side(each); more(each)
            }
        }
    }
}

/** Preguntas de Claude Code: una por pantalla, selección única o múltiple, u otra respuesta escrita. */
@Composable
fun QuestionPanel(ui: Ui, r: PendingRequest, settled: Boolean) {
    val questions = r.questions.orEmpty()
    var index by remember(r.id) { mutableStateOf(0) }
    val chosen = remember(r.id) { mutableStateListOf<Set<String>>().apply { repeat(questions.size) { add(emptySet()) } } }
    val free = remember(r.id) { mutableStateListOf<String>().apply { repeat(questions.size) { add("") } } }
    var sent by remember(r.id) { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    val q = questions.getOrNull(index) ?: return
    fun answer(i: Int): String {
        val text = free[i].trim()
        val labels = questions[i].options.map { it.label }.filter { it in chosen[i] }
        return when {
            questions[i].multiSelect -> (labels + listOfNotNull(text.ifEmpty { null })).joinToString(", ")
            text.isNotEmpty() -> text
            else -> labels.firstOrNull().orEmpty()
        }
    }
    Panel(Modifier.fillMaxSize().imePadding(), accent = C.amber, pad = 12.dp) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            AgentBadge(r.agent); Spacer(Modifier.width(8.dp))
            Text(tr("? Pregunta") + if (questions.size > 1) " " + tr("{0} de {1}", index + 1, questions.size) else "", color = C.amber, fontSize = 15.sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.width(10.dp))
            Text(projectLabel(r.project), color = C.text, fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            Text(ago(r.createdAt, ui.conn.clockOffsetSec), color = C.text3, fontSize = 12.sp)
        }
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState()).padding(top = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(q.question, color = C.text, fontSize = 18.sp, lineHeight = 23.sp, fontWeight = FontWeight.ExtraBold)
            if (q.multiSelect) Text(tr("Puedes marcar varias."), color = C.text3, fontSize = 12.sp)
            q.options.forEach { o ->
                val on = o.label in chosen[index]
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 48.dp).clip(RoundedCornerShape(14.dp)).background(if (on) C.cyanDim else C.surface2)
                        .border(1.dp, if (on) C.cyan else C.line, RoundedCornerShape(14.dp))
                        .clickable(enabled = settled) {
                            chosen[index] = if (q.multiSelect) (if (on) chosen[index] - o.label else chosen[index] + o.label) else setOf(o.label)
                            if (!q.multiSelect) free[index] = ""
                        }.padding(horizontal = 12.dp, vertical = 7.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(if (q.multiSelect) (if (on) "☑" else "☐") else (if (on) "●" else "○"), color = if (on) C.cyan else C.text2, fontSize = 18.sp)
                    Column(Modifier.padding(start = 10.dp)) {
                        Text(o.label, color = C.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        if (o.description.isNotBlank()) Text(o.description, color = C.text2, fontSize = 12.sp, lineHeight = 16.sp)
                    }
                }
            }
            OutlinedTextField(free[index], { free[index] = it.take(1000); if (!q.multiSelect && it.isNotEmpty()) chosen[index] = emptySet() },
                label = { Text(tr("Otra respuesta")) }, modifier = Modifier.fillMaxWidth(),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done), keyboardActions = KeyboardActions(onDone = { focus.clearFocus() }))
        }
        if (isPortrait()) SecondaryButton(tr(r.openTarget.label), Modifier.fillMaxWidth().padding(top = 7.dp), color = C.text2, compact = true) { ui.send(ClientCommand("open", requestId = r.id)) }
        Row(Modifier.padding(top = 7.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (index > 0) SecondaryButton(tr("‹ Anterior"), Modifier.weight(0.8f), compact = true) { index-- }
            if (!isPortrait()) SecondaryButton(tr(r.openTarget.label), Modifier.weight(1f), color = C.text2, compact = true) { ui.send(ClientCommand("open", requestId = r.id)) }
            val last = index == questions.lastIndex
            val ready = settled && !sent && (if (last) questions.indices.all { answer(it).isNotEmpty() } else answer(index).isNotEmpty())
            PrimaryButton(if (!last) tr("Siguiente ›") else if (sent) tr("Enviando…") else tr("Enviar respuesta"), Modifier.weight(1.4f), color = C.cyan, enabled = ready) {
                if (!last) index++ else {
                    sent = true; focus.clearFocus()
                    ui.send(ClientCommand("answer", requestId = r.id, answers = questions.indices.map { answer(it) }))
                }
            }
        }
    }
    // Si el Mac no confirma, se puede volver a intentar.
    if (sent) LaunchedEffect(r.id) { delay(5000); sent = false }
}
