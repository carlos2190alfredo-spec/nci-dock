package com.nciautomation.dock.ui

import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** El dock se dibuja en columnas cuando la pantalla es más alta que ancha. */
@Composable
fun isPortrait(): Boolean = LocalConfiguration.current.let { it.screenHeightDp > it.screenWidthDp }

data class Choice(val id: String, val title: String, val note: String? = null)

/** Opciones excluyentes bien visibles: todas con borde; la elegida, rellena y con ✓. */
@Composable
fun ChoiceBar(choices: List<Choice>, selected: String, modifier: Modifier = Modifier, stacked: Boolean = false, onPick: (String) -> Unit) {
    val option: @Composable (Choice, Modifier) -> Unit = { c, m ->
        val on = c.id == selected
        val shape = RoundedCornerShape(15.dp)
        val src = remember { MutableInteractionSource() }
        Column(
            m.pressScale(src, 0.96f).heightIn(min = if (c.note == null) 44.dp else 60.dp).clip(shape)
                .background(if (on) Brush.linearGradient(listOf(C.accentHi, C.cyan)) else Brush.verticalGradient(listOf(Color(0x1FFFFFFF), Color(0x0BFFFFFF))))
                .border(1.5.dp, if (on) C.cyan else C.text3.copy(alpha = 0.6f), shape)
                .clickable(src, LocalIndication.current, role = Role.RadioButton) { onPick(c.id) }
                .semantics { this.selected = on }.padding(horizontal = 6.dp, vertical = 6.dp),
            horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
        ) {
            Text((if (on) "✓ " else "") + c.title, color = if (on) C.onSolid else C.text, fontSize = if (c.note == null) 14.sp else 17.sp,
                fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center)
            c.note?.let { Text(it, color = if (on) C.onSolid else C.text2, fontSize = 11.sp, textAlign = TextAlign.Center, maxLines = 2) }
        }
    }
    if (stacked) Column(modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) { choices.forEach { option(it, Modifier.fillMaxWidth()) } }
    else Row(modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { choices.forEach { option(it, Modifier.weight(1f)) } }
}
