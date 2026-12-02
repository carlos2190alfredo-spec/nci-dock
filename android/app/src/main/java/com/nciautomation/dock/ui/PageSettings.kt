package com.nciautomation.dock.ui

import com.nciautomation.dock.data.tr
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nciautomation.dock.DockApp
import com.nciautomation.dock.data.DockPages
import com.nciautomation.dock.data.DockSettings

@Composable
fun PagesSection(app: DockApp, s: DockSettings) {
    Section(tr("Páginas del tablero")) {
        Text(tr("Activa, oculta y reordena. Se cambia de página deslizando o con la barra inferior."), color = C.text2, fontSize = 14.sp)
        s.pageOrder.forEachIndexed { i, id ->
            val info = PAGE_INFO.getValue(id)
            Row(Modifier.fillMaxWidth().padding(top = 6.dp).heightIn(min = 52.dp).background(C.surface2, RoundedCornerShape(14.dp)).padding(start = 12.dp, end = 4.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(info.icon, C.cyan, 20.dp)
                Text(tr(info.title), color = C.text, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f).padding(start = 10.dp))
                MoveButton("↑", i > 0) { app.settings.update { it.copy(pageOrder = it.pageOrder.swap(i, i - 1)) } }
                MoveButton("↓", i < s.pageOrder.lastIndex) { app.settings.update { it.copy(pageOrder = it.pageOrder.swap(i, i + 1)) } }
                if (id == "inicio") Text(tr("Siempre"), color = C.text3, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 12.dp))
                else {
                    val visible = id !in s.hiddenPages
                    SecondaryButton(if (visible) tr("Visible") else tr("Oculta"), Modifier.padding(start = 6.dp).width(90.dp), color = if (visible) C.green else C.text3, compact = true) {
                        app.settings.update { it.copy(hiddenPages = if (visible) it.hiddenPages + id else it.hiddenPages - id) }
                    }
                }
            }
        }
    }
}

private fun List<String>.swap(a: Int, b: Int): List<String> = toMutableList().also { val t = it[a]; it[a] = it[b]; it[b] = t }

@Composable
private fun MoveButton(label: String, enabled: Boolean, onClick: () -> Unit) {
    Box(Modifier.size(48.dp).clip(CircleShape).clickable(enabled = enabled, onClick = onClick), contentAlignment = Alignment.Center) {
        Text(label, color = if (enabled) C.text else C.text3.copy(alpha = 0.35f), fontSize = 20.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun HomeWidgetsSection(app: DockApp, s: DockSettings) {
    var editing by remember { mutableStateOf<Int?>(null) }
    val names = listOf(tr("Arriba izquierda"), tr("Abajo izquierda"), tr("Arriba derecha"), tr("Abajo derecha"))
    Section(tr("Widgets de Inicio")) {
        Text(tr("El centro siempre muestra la decisión pendiente o los agentes. Elige los cuatro huecos laterales."), color = C.text2, fontSize = 14.sp)
        listOf(0, 2, 1, 3).chunked(2).forEach { row ->
            Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                row.forEach { i ->
                    Column(Modifier.weight(1f).heightIn(min = 60.dp).clip(RoundedCornerShape(14.dp)).background(C.surface2).clickable { editing = i }.padding(10.dp)) {
                        Text(names[i], color = C.text3, fontSize = 12.sp)
                        Text(DockPages.WIDGETS.firstOrNull { it.first == s.homeSlots[i] }?.second?.let { tr(it) } ?: s.homeSlots[i], color = C.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
        SecondaryButton(tr("Restablecer"), Modifier.padding(top = 8.dp), compact = true) { app.settings.update { it.copy(homeSlots = DockPages.DEFAULT_SLOTS) } }
    }
    editing?.let { slot ->
        DockDialog(onDismissRequest = { editing = null }, containerColor = C.surface, title = { Text(names[slot], color = C.text) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                DockPages.WIDGETS.forEach { (id, label) ->
                    Text((if (s.homeSlots[slot] == id) "●  " else "○  ") + tr(label), color = if (s.homeSlots[slot] == id) C.cyan else C.text, fontSize = 17.sp,
                        modifier = Modifier.fillMaxWidth().clickable {
                            app.settings.update { st -> st.copy(homeSlots = st.homeSlots.toMutableList().also { it[slot] = id }) }; editing = null
                        }.padding(vertical = 13.dp))
                }
            } },
            confirmButton = { DialogButton({ editing = null }) { Text(tr("Cerrar"), color = C.cyan) } })
    }
}

@Composable
fun DecisionWindowSection(app: DockApp, s: DockSettings) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    Section(tr("Ventana de decisiones")) {
        ToggleRow(tr("Abrir a pantalla completa"), tr("Cuando un agente pide permiso o hace una pregunta. Despierta el modo ambiente."), s.popup) { v -> app.settings.update { it.copy(popup = v) } }
        ToggleRow(tr("Vibrar al llegar"), null, s.vibrate) { v -> app.settings.update { it.copy(vibrate = v) } }
        ToggleRow(tr("Abrirse también sobre otras apps"), tr("Requiere el permiso «Mostrar sobre otras apps»."), s.popupOverApps) { v -> app.settings.update { it.copy(popupOverApps = v) } }
        val granted = android.provider.Settings.canDrawOverlays(ctx)
        Text(if (granted) tr("● Permiso concedido. En MIUI activa también «Mostrar ventanas emergentes en segundo plano» (Ajustes › Apps › NCI Dock › Otros permisos).")
             else tr("! Permiso no concedido: con otra app delante solo llegará una notificación."), color = if (granted) C.green else C.amber, fontSize = 13.sp)
        SecondaryButton(if (granted) tr("Revisar permiso") else tr("Conceder permiso"), Modifier.padding(top = 8.dp), compact = true) {
            try {
                ctx.startActivity(android.content.Intent(android.provider.Settings.ACTION_MANAGE_OVERLAY_PERMISSION, android.net.Uri.parse("package:" + ctx.packageName)))
            } catch (_: Exception) {}
        }
    }
}

@Composable
fun ConnectionOptionsSection(app: DockApp, s: DockSettings) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val conn by app.repo.conn.collectAsState()
    var picking by remember { mutableStateOf(false) }
    val askBt = androidx.activity.compose.rememberLauncherForActivityResult(androidx.activity.result.contract.ActivityResultContracts.RequestPermission()) { app.repo.reconnect() }
    Section(tr("Cable, Wi‑Fi y Bluetooth")) {
        val via = when (conn.via) { "usb" -> tr("cable USB"); "wifi" -> "Wi‑Fi"; "bluetooth" -> "Bluetooth"; else -> tr("ninguno") }
        Text(tr("Ahora: ") + (if (conn.link == com.nciautomation.dock.data.Link.CONNECTED) via + (if (conn.latencyMs >= 0) tr(" · ida y vuelta {0} ms", conn.latencyMs) else "") else tr("sin conexión")), color = C.cyan, fontSize = 15.sp, fontWeight = FontWeight.Bold)
        Text(tr("Orden: cable, Wi‑Fi y Bluetooth. El cambio es automático."), color = C.text3, fontSize = 13.sp)
        ToggleRow(tr("Usar cable USB"), tr("Necesita la depuración USB activa y este Mac autorizado."), s.useUsb) { v -> app.settings.update { it.copy(useUsb = v) }; app.repo.reconnect() }
        ToggleRow(tr("Usar Bluetooth como respaldo"), tr("Vincula antes el Mac en Ajustes › Bluetooth y actívalo en el menú de NCI Dock."), s.useBluetooth) { v ->
            app.settings.update { it.copy(useBluetooth = v) }
            if (v && android.os.Build.VERSION.SDK_INT >= 31 && !com.nciautomation.dock.data.BluetoothTransport.hasPermission(ctx)) askBt.launch(android.Manifest.permission.BLUETOOTH_CONNECT)
            app.repo.reconnect()
        }
        if (s.useBluetooth) SecondaryButton(tr("Elegir el Mac vinculado"), compact = true) { picking = true }
        Text(tr("Velocidad del trackpad"), color = C.text, fontSize = 15.sp, modifier = Modifier.padding(top = 10.dp))
        androidx.compose.material3.Slider(s.pointerSpeed, { v -> app.settings.update { it.copy(pointerSpeed = v) } }, valueRange = 0.6f..3.5f)
    }
    if (picking) {
        val list = com.nciautomation.dock.data.BluetoothTransport.bonded(ctx)
        DockDialog(onDismissRequest = { picking = false }, containerColor = C.surface, title = { Text(tr("Dispositivos vinculados"), color = C.text) },
            text = { Column(Modifier.verticalScroll(rememberScrollState())) {
                if (list.isEmpty()) Text(tr("No hay dispositivos vinculados o Bluetooth está apagado."), color = C.text2)
                list.forEach { (name, address) ->
                    Text((if (s.btAddress == address) "●  " else "○  ") + name, color = C.text, fontSize = 16.sp,
                        modifier = Modifier.fillMaxWidth().clickable { app.settings.update { it.copy(btAddress = address) }; picking = false; app.repo.reconnect() }.padding(vertical = 13.dp))
                }
            } },
            confirmButton = { DialogButton({ picking = false }) { Text(tr("Cerrar"), color = C.cyan) } })
    }
}

@Composable
fun AppearanceSection(app: DockApp, s: DockSettings) {
    Section(tr("Apariencia y comportamiento")) {
        Text(tr("Color del tema"), color = C.text, fontSize = 16.sp)
        Palettes.all.chunked(if (isPortrait()) 2 else 4).forEach { row -> Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            row.forEach { p ->
                val on = s.theme == p.id
                Row(Modifier.weight(1f).heightIn(min = 50.dp).clip(RoundedCornerShape(14.dp)).background(if (on) p.accent.copy(alpha = 0.2f) else C.surface2)
                    .clickable { app.settings.update { it.copy(theme = p.id) } }.padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                    Box(Modifier.size(18.dp).background(p.accent, CircleShape))
                    Spacer(Modifier.width(7.dp))
                    Text(tr(p.name), color = C.text, fontSize = 14.sp, fontWeight = if (on) FontWeight.ExtraBold else FontWeight.Medium, maxLines = 1)
                }
            }
        } }
        Spacer(Modifier.height(4.dp))
        ToggleRow(tr("Noche cálida automática"), tr("De 20:00 a 7:00 usa tonos cálidos casi sin azul."), s.nightAuto) { v -> app.settings.update { it.copy(nightAuto = v) } }
        ToggleRow(tr("Modo ambiente"), tr("Tras el tiempo de inactividad (sección Pantalla) muestra un reloj grande y atenuado."), s.ambient) { v -> app.settings.update { it.copy(ambient = v) } }
        ToggleRow(tr("Saltar a Inicio cuando llegue una decisión"), null, s.jumpToDecision) { v -> app.settings.update { it.copy(jumpToDecision = v) } }
        ToggleRow(tr("Mostrar títulos de reuniones"), tr("Apagado: el título se ve solo al tocar el widget."), s.showEventTitle) { v -> app.settings.update { it.copy(showEventTitle = v) } }
    }
}
