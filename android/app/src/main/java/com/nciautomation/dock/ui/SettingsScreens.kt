package com.nciautomation.dock.ui

import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import com.nciautomation.dock.data.tr
import com.nciautomation.dock.data.I18n
import com.nciautomation.dock.R
import androidx.compose.ui.res.painterResource
import androidx.compose.foundation.Image
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.journeyapps.barcodescanner.ScanContract
import com.journeyapps.barcodescanner.ScanOptions
import com.nciautomation.dock.BuildConfig
import com.nciautomation.dock.DockApp
import com.nciautomation.dock.MainActivity
import com.nciautomation.dock.data.Link
import com.nciautomation.dock.data.SettingsStore
import com.nciautomation.dock.kiosk.Kiosk
import com.nciautomation.dock.net.Base32
import com.nciautomation.dock.notif.NotifStore
import kotlinx.coroutines.launch

@Composable
fun Section(title: String, content: @Composable () -> Unit) {
    Panel(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
        Text(title, color = C.text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.height(8.dp))
        content()
    }
}

@Composable
fun ToggleRow(label: String, note: String?, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp).clickable { onChange(!checked) }, verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(label, color = C.text, fontSize = 16.sp)
            if (note != null) Text(note, color = C.text3, fontSize = 13.sp)
        }
        Switch(checked, onChange, colors = SwitchDefaults.colors(checkedTrackColor = C.cyan, checkedThumbColor = C.bg))
    }
}

/** El título va en dos idiomas para que se encuentre aunque la app esté en uno que no se entiende. */
@Composable
fun LanguageSection(app: DockApp, s: com.nciautomation.dock.data.DockSettings) {
    Section("Idioma · Language") {
        fun pick(code: String) {
            app.settings.update { it.copy(language = code) }; I18n.select(code); app.createChannels()
            // El Mac escribe en el idioma del teléfono: se le avisa del cambio.
            if (app.repo.conn.value.link == Link.CONNECTED) app.repo.send(com.nciautomation.dock.net.ClientCommand("snapshot", appVersion = BuildConfig.VERSION_NAME, lang = I18n.code))
        }
        // Textos fijos en cada idioma: se reconocen aunque la app esté en uno que no se entiende.
        val options = I18n.choices.sortedBy { it.second }.map { Choice(it.first, it.second) } + Choice("", "Automático · Auto")
        ChoiceBar(options, s.language, stacked = isPortrait()) { pick(it) }
        Text(tr("«Automático» usa el idioma del teléfono."), color = C.text3, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
    }
}

/** Versión instalada, aviso de versión nueva y descarga verificada. La instalación la confirma la persona en Android. */
@Composable
fun UpdatesSection(app: DockApp, s: com.nciautomation.dock.data.DockSettings) {
    val state by app.updates.state.collectAsState()
    val ctx = LocalContext.current
    Section(tr("Actualizaciones")) {
        Text(tr("Versión instalada: {0}", BuildConfig.VERSION_NAME), color = C.text2, fontSize = 14.sp)
        if (!app.updates.configured) {
            Text(tr("Esta compilación no tiene una dirección de actualizaciones."), color = C.text3, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
            return@Section
        }
        val st = state
        val info = st.newer
        when (st) {
            is com.nciautomation.dock.data.UpdateState.Checking -> Text(tr("Buscando…"), color = C.text2, fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp))
            is com.nciautomation.dock.data.UpdateState.UpToDate -> Text(tr("Tienes la versión más reciente."), color = C.green, fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp))
            is com.nciautomation.dock.data.UpdateState.Failed -> Text(st.message, color = C.amber, fontSize = 14.sp, modifier = Modifier.padding(top = 6.dp))
            is com.nciautomation.dock.data.UpdateState.Downloading -> Text(tr("Descargando {0} · {1} %", st.info.version, st.percent), color = C.cyan, fontSize = 15.sp, modifier = Modifier.padding(top = 6.dp))
            is com.nciautomation.dock.data.UpdateState.Ready -> {
                Text(tr("Versión {0} descargada y verificada.", st.info.version), color = C.green, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp))
                Text(tr("Toca «Instalar ahora» y confirma en Android. No hace falta desinstalar. Si falla, ábrela en Descargas: «{0}».", st.fileName), color = C.text2, fontSize = 14.sp)
                PrimaryButton(tr("Instalar ahora"), Modifier.padding(top = 8.dp), color = C.green) { app.updates.install() }
                SecondaryButton(tr("Abrir Descargas"), Modifier.padding(top = 8.dp), compact = true) {
                    try { ctx.startActivity(Intent(android.app.DownloadManager.ACTION_VIEW_DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
                }
            }
            is com.nciautomation.dock.data.UpdateState.Available -> {
                Text(tr("Hay una versión nueva: {0}", st.info.version), color = C.green, fontSize = 16.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(top = 6.dp))
                if (st.info.notes.isNotBlank()) Text(st.info.notes, color = C.text2, fontSize = 14.sp)
                PrimaryButton(tr("Descargar {0}", st.info.version), Modifier.padding(top = 8.dp), color = C.cyan) { app.updates.download() }
            }
            else -> {}
        }
        if (info == null || st is com.nciautomation.dock.data.UpdateState.Failed) SecondaryButton(tr("Buscar ahora"), Modifier.padding(top = 8.dp), compact = true) { app.updates.check() }
        ToggleRow(tr("Buscar actualizaciones automáticamente"), tr("Solo se descarga un archivo pequeño de GitHub. No se envía ningún dato tuyo."), s.updateChecks) { v -> app.settings.update { it.copy(updateChecks = v) } }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(act: MainActivity, app: DockApp) {
    val s by app.settings.state.collectAsState()
    val conn by app.repo.conn.collectAsState()
    val snap by app.repo.snapshot.collectAsState()
    val listener by NotifStore.listenerConnected.collectAsState()
    val ctx = LocalContext.current
    val pairing = remember(conn) { app.repo.pairing.load() }
    var showApps by remember { mutableStateOf(false) }
    var city by remember { mutableStateOf(s.city) }
    var cityMsg by remember { mutableStateOf<String?>(null) }
    var pinDialog by remember { mutableStateOf(false) }
    var info by remember { mutableStateOf<String?>(null) }

    LazyColumn(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout).imePadding().padding(horizontal = 14.dp)) {
        item {
            Row(Modifier.padding(vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                SecondaryButton(tr("‹ Tablero")) { act.go(Screen.Dashboard) }
                Spacer(Modifier.width(12.dp))
                Text(tr("Ajustes"), color = C.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
            }
        }
        item { LanguageSection(app, s) }
        item { UpdatesSection(app, s) }
        item { Section(tr("Primeros pasos")) {
            Text(tr("Permisos de avisos, ventanas, batería y clima, en un solo lugar."), color = C.text2, fontSize = 14.sp)
            SecondaryButton(tr("Abrir primeros pasos"), Modifier.padding(top = 8.dp), compact = true) { act.go(Screen.Setup) }
        } }
        item {
            Section(tr("Conexión con el Mac")) {
                if (pairing == null) {
                    Text(tr("Sin emparejar."), color = C.amber, fontSize = 16.sp)
                    PrimaryButton(tr("Emparejar"), Modifier.padding(top = 8.dp)) { act.go(Screen.Pairing) }
                } else {
                    Text("${pairing.macName} · ${pairing.host}:${pairing.port}", color = C.text, fontSize = 16.sp)
                    Text(tr("Huella del Mac: {0} · Estado: {1}", pairing.macFingerprint, linkText(conn.link)), color = C.text3, fontSize = 13.sp)
                    snap?.trustUntil?.let { u ->
                        Text(tr("Permiso válido hasta ") + java.text.SimpleDateFormat(android.text.format.DateFormat.getBestDateTimePattern(I18n.locale, "EEEdMMMhmma"), I18n.locale)
                            .format(java.util.Date(((u - conn.clockOffsetSec) * 1000).toLong())) + tr(" (se renueva cada 5 días en el Mac)"), color = C.green, fontSize = 13.sp)
                        SecondaryButton(tr("Renovar ahora en el Mac"), Modifier.padding(top = 6.dp), compact = true) { app.repo.send(com.nciautomation.dock.net.ClientCommand("renew")) }
                    }
                    FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SecondaryButton(tr("Reconectar")) { app.repo.nudge() }
                        SecondaryButton(tr("Emparejar de nuevo")) { act.go(Screen.Pairing) }
                        SecondaryButton(tr("Olvidar este Mac"), color = C.red) { app.repo.unpair(); act.go(Screen.Pairing) }
                    }
                }
            }
        }
        item { DecisionWindowSection(app, s) }
        item { AlertsSection(app, s) }
        item { ConnectionOptionsSection(app, s) }
        item { DiagnosticsSection(app) }
        item { PagesSection(app, s) }
        item { HomeWidgetsSection(app, s) }
        item { AppearanceSection(app, s) }
        item {
            Section(tr("Avisos del teléfono")) {
                val low = NotifStore.blockedByLowRam(ctx)
                val granted = NotifStore.permissionGranted(ctx)
                Text(when {
                    !NotifStore.available -> tr("Esta variante (sideload) no incluye acceso a notificaciones porque Play Protect bloquea esa función fuera de la tienda. Instala la variante completa por USB para activarlo.")
                    low -> tr("Android {0} en un equipo de poca RAM no permite que otras apps lean avisos. Seguirás viendo las notificaciones normales del sistema y los eventos del Mac.", Build.VERSION.RELEASE)
                    !granted -> tr("Permiso de acceso a notificaciones: no concedido.")
                    else -> tr("Permiso concedido") + if (listener) tr(" · servicio activo") else tr(" · servicio sin conectar")
                }, color = if (low || !granted) C.amber else C.text2, fontSize = 14.sp)
                if (!low && NotifStore.available) FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryButton(if (granted) tr("Revisar permiso") else tr("Conceder permiso")) {
                        ctx.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    }
                    SecondaryButton(tr("Elegir apps ({0})", s.notifApps.size)) { showApps = true }
                }
                ToggleRow(tr("Mostrar contenido en el tablero"), tr("Por defecto solo se ve la app. Los avisos marcados como privados nunca muestran contenido."), s.showNotifContent) { v ->
                    app.settings.update { it.copy(showNotifContent = v) }
                }
            }
        }
        item {
            Section(tr("Pantalla")) {
                ToggleRow(tr("Pantalla siempre encendida"), tr("El dock no se apaga solo. Sin cargador gasta batería: déjalo enchufado."), s.alwaysOn) { v -> app.settings.update { it.copy(alwaysOn = v) } }
                SecondaryButton(tr("Evitar que Android cierre el dock"), compact = true) {
                    try { ctx.startActivity(Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS)) } catch (_: Exception) {}
                }
                Text(tr("En MIUI activa además Ajustes › Apps › NCI Dock › «Inicio automático» y Ahorro de batería › «Sin restricciones»."), color = C.text3, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp, bottom = 6.dp))
                ToggleRow(tr("Mantener encendida mientras carga"), null, s.keepOnWhileCharging) { v -> app.settings.update { it.copy(keepOnWhileCharging = v) } }
                Text(tr("Atenuar o pasar a ambiente tras: ") + if (s.dimAfterMin == 0) tr("nunca") else "${s.dimAfterMin} min", color = C.text, fontSize = 16.sp, modifier = Modifier.padding(top = 8.dp))
                Slider(s.dimAfterMin.toFloat(), { v -> app.settings.update { it.copy(dimAfterMin = v.toInt()) } }, valueRange = 0f..30f, steps = 5)
                ToggleRow(tr("Brillo de escritorio propio"), tr("Si está apagado se usa el brillo del sistema."), s.deskBrightness >= 0) { v ->
                    app.settings.update { it.copy(deskBrightness = if (v) 0.5f else -1f) }
                }
                if (s.deskBrightness >= 0) Slider(s.deskBrightness, { v -> app.settings.update { it.copy(deskBrightness = v) } }, valueRange = 0.05f..1f)
                ToggleRow(tr("Sonido al llegar una decisión"), null, s.chime) { v -> app.settings.update { it.copy(chime = v) } }
            }
        }
        item {
            Section(tr("Clima")) {
                ToggleRow(tr("Mostrar clima"), tr("Fuente: Open‑Meteo (CC BY 4.0), cada 30 min. Requiere Internet."), s.weatherEnabled) { v ->
                    app.settings.update { it.copy(weatherEnabled = v) }; app.weather.start()
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(city, { city = it }, label = { Text(tr("Ciudad")) }, singleLine = true, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    SecondaryButton(tr("Guardar")) { cityMsg = tr("Buscando…"); app.weather.setCity(city) { ok -> cityMsg = if (ok) tr("Ciudad actualizada") else tr("No se encontró la ciudad o no hay Internet") } }
                }
                cityMsg?.let { Text(it, color = C.text3, fontSize = 13.sp) }
            }
        }
        item {
            Section(tr("Temporizador")) {
                Text(tr("Dispositivo que emite el aviso de los temporizadores creados en el dock:"), color = C.text2, fontSize = 14.sp)
                FlowRow(Modifier.padding(top = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("dock" to tr("Dock"), "mac" to "Mac", "both" to tr("Ambos")).forEach { (k, l) ->
                        if (s.timerAlertOn == k) PrimaryButton(l) {} else SecondaryButton(l) { app.settings.update { it.copy(timerAlertOn = k) } }
                    }
                }
                Text(tr("Los temporizadores del dock no se sincronizan con la app Reloj (no tiene API pública). Siri en el Mac: Atajo «Abrir URL» ncidock://timer/start?minutes=25&label=Enfoque&source=siri"),
                    color = C.text3, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
            }
        }
        item {
            Section(tr("Modo")) {
                val owner = Kiosk.isDeviceOwner(ctx)
                ModeCard(tr("1 · Prueba"), tr("La app se abre y se cierra normalmente."), s.mode == "test") {
                    Kiosk.exitKiosk(act); Kiosk.setHomeAlias(ctx, false); app.settings.update { it.copy(mode = "test") }
                }
                ModeCard(tr("2 · Escritorio"), tr("NCI Dock como pantalla de inicio: Inicio vuelve al tablero.") + if (Kiosk.isDefaultHome(ctx)) " " + tr("(activo)") else "", s.mode == "desktop") {
                    Kiosk.setHomeAlias(ctx, true); app.settings.update { it.copy(mode = "desktop") }; Kiosk.openHomeSettings(act)
                }
                ModeCard(tr("3 · Quiosco"), if (owner) tr("Propietario de dispositivo activo: solo NCI Dock, Claude, ChatGPT, Ajustes y el teclado.")
                    else tr("Sin propietario de dispositivo: se usará «fijar pantalla». El quiosco administrado requiere el procedimiento de docs/KIOSK.md."), s.mode == "kiosk") {
                    if (s.pinHash.isEmpty()) { pinDialog = true } else {
                        app.settings.update { it.copy(mode = "kiosk") }
                        info = Kiosk.enterKiosk(act); act.go(Screen.Dashboard)
                    }
                }
                Text(tr("Salida de mantenimiento: mantén pulsado el logo en el tablero y escribe el PIN."), color = C.text3, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp))
                SecondaryButton(if (s.pinHash.isEmpty()) tr("Definir PIN de mantenimiento") else tr("Cambiar PIN"), Modifier.padding(top = 6.dp)) { pinDialog = true }
            }
        }
        item {
            Section(tr("Integraciones del Mac")) {
                val list = snap?.integrations.orEmpty()
                if (list.isEmpty()) Text(tr("Disponible al conectar con el Mac."), color = C.text3, fontSize = 14.sp)
                list.forEach { i ->
                    val (mark, color) = when (i.status) { "connected" -> tr("● Conectada") to C.cyan; "needsSetup" -> tr("◐ Requiere configuración") to C.amber; "denied" -> tr("✕ Permiso denegado") to C.red; else -> tr("○ No disponible") to C.text3 }
                    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Column(Modifier.weight(1f)) {
                            Text(i.name, color = C.text, fontSize = 16.sp)
                            Text(i.note, color = C.text3, fontSize = 13.sp)
                        }
                        Text(mark, color = color, fontSize = 14.sp)
                    }
                }
            }
        }
        item {
            Section(tr("Mantenimiento")) {
                Text(tr("NCI Dock {0} ({1}) · {2} {3} · Android {4} (API {5})", BuildConfig.VERSION_NAME, if (BuildConfig.DEBUG) tr("desarrollo") else tr("compilación local"), Build.MANUFACTURER, Build.MODEL, Build.VERSION.RELEASE, Build.VERSION.SDK_INT),
                    color = C.text2, fontSize = 14.sp)
                FlowRow(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    SecondaryButton(tr("Ajustes de Android")) { ctx.startActivity(Intent(Settings.ACTION_SETTINGS)) }
                    if (Kiosk.inLockTask(ctx)) SecondaryButton(tr("Salir del quiosco"), color = C.amber) { Kiosk.exitKiosk(act); app.settings.update { it.copy(mode = "test") } }
                    if (Kiosk.isDeviceOwner(ctx)) SecondaryButton(tr("Quitar propietario"), color = C.red) { Kiosk.releaseDeviceOwner(act); app.settings.update { it.copy(mode = "test") } }
                }
                Spacer(Modifier.height(30.dp))
            }
        }
    }
    if (showApps) AppPicker(app, s.notifApps) { showApps = false }
    if (pinDialog) PinSetDialog(app) { pinDialog = false }
    info?.let { DockDialog(onDismissRequest = { info = null }, confirmButton = { DialogButton({ info = null }) { Text("OK", color = C.cyan) } }, text = { Text(it) }, containerColor = C.surface) }
}

fun linkText(l: Link) = when (l) {
    Link.CONNECTED -> tr("conectado"); Link.CONNECTING -> tr("conectando"); Link.MAC_SLEEPING -> tr("Mac en reposo"); Link.NO_WIFI -> tr("sin Wi‑Fi")
    Link.UNREACHABLE -> tr("sin conexión"); Link.REVOKED -> tr("revocado"); Link.UNPAIRED -> tr("sin emparejar"); Link.EXPIRED -> tr("permiso vencido")
}

@Composable
fun ModeCard(title: String, note: String, selected: Boolean, onClick: () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp).heightIn(min = 56.dp)
        .background(if (selected) C.cyanDim else C.surface2, RoundedCornerShape(12.dp)).clickable(onClick = onClick).padding(12.dp)) {
        Text((if (selected) "● " else "○ ") + title, color = if (selected) C.cyan else C.text, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        Text(note, color = C.text2, fontSize = 14.sp)
    }
}

@Composable
fun AppPicker(app: DockApp, selected: Set<String>, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val apps = remember {
        val pm = ctx.packageManager
        pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER), 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .filter { it.first != ctx.packageName }.distinctBy { it.first }.sortedBy { it.second.lowercase() }
    }
    DockDialog(onDismissRequest = onClose, containerColor = C.surface, title = { Text(tr("Apps que aparecen en el tablero"), color = C.text) },
        text = { Column(Modifier.verticalScroll(rememberScrollState())) {
            apps.forEach { (pkg, label) ->
                val on = pkg in selected
                Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).clickable {
                    app.settings.update { it.copy(notifApps = if (on) it.notifApps - pkg else it.notifApps + pkg) }
                }, verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(on, null, colors = CheckboxDefaults.colors(checkedColor = C.cyan))
                    Text(label, color = C.text, fontSize = 16.sp)
                }
            }
        } },
        confirmButton = { DialogButton(onClose) { Text(tr("Listo"), color = C.cyan, fontSize = 17.sp) } })
}

@Composable
fun PinSetDialog(app: DockApp, onClose: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    val ctx = LocalContext.current
    DockDialog(onDismissRequest = onClose, containerColor = C.surface, title = { Text(tr("PIN de mantenimiento"), color = C.text) },
        text = { Column {
            Text(tr("De 4 a 8 dígitos. Sirve para salir del quiosco. Si lo olvidas, consulta la recuperación en docs/KIOSK.md."), color = C.text2, fontSize = 14.sp)
            OutlinedTextField(pin, { if (it.length <= 8 && it.all(Char::isDigit)) pin = it }, singleLine = true,
                visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
        } },
        confirmButton = { DialogButton(onClick = {
            app.settings.update { it.copy(pinHash = SettingsStore.hashPin(pin, ctx.packageName + Build.FINGERPRINT.hashCode())) }; onClose()
        }, enabled = pin.length >= 4) { Text(tr("Guardar"), color = C.cyan) } },
        dismissButton = { DialogButton(onClose) { Text(tr("Cancelar"), color = C.text2) } })
}

@Composable
fun MaintenanceDialog(act: MainActivity, app: DockApp, onClose: () -> Unit) {
    val s = app.settings.state.value
    var pin by remember { mutableStateOf("") }
    var error by remember { mutableStateOf(false) }
    val ctx = LocalContext.current
    DockDialog(onDismissRequest = onClose, containerColor = C.surface, title = { Text(tr("Mantenimiento"), color = C.text) },
        text = { Column {
            if (s.pinHash.isNotEmpty()) {
                OutlinedTextField(pin, { if (it.length <= 8) pin = it }, label = { Text("PIN") }, singleLine = true, isError = error,
                    visualTransformation = PasswordVisualTransformation(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword))
                if (error) Text(tr("PIN incorrecto"), color = C.red)
            } else Text(tr("Sin PIN definido: acceso directo a Ajustes."), color = C.text2)
        } },
        confirmButton = { DialogButton(onClick = {
            if (s.pinHash.isEmpty() || SettingsStore.pinMatches(pin, s.pinHash, ctx.packageName + Build.FINGERPRINT.hashCode())) {
                Kiosk.exitKiosk(act); onClose(); act.go(Screen.Settings)
            } else error = true
        }, modifier = Modifier.heightIn(min = 48.dp)) { Text(tr("Entrar"), color = C.cyan, fontSize = 17.sp) } },
        dismissButton = { DialogButton(onClose, modifier = Modifier.heightIn(min = 48.dp)) { Text(tr("Cancelar"), color = C.text2, fontSize = 17.sp) } })
}

/** Emparejamiento: QR (ncidock://pair?...) o código manual con IP y puerto. */
@Composable
fun PairingScreen(act: MainActivity, app: DockApp) {
    val scope = rememberCoroutineScope()
    var host by remember { mutableStateOf(app.repo.pairing.load()?.host ?: "") }
    var port by remember { mutableStateOf("47420") }
    var code by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    var msg by remember { mutableStateOf<Pair<String, Color>?>(null) }

    fun doPair(h: String, p: Int, tokenText: String, fp: String?) {
        val token = Base32.decode(tokenText)
        if (token == null || token.size != 10) { msg = tr("Código inválido: deben ser 16 caracteres.") to C.red; return }
        busy = true; msg = tr("Emparejando con {0}…", h) to C.text2
        scope.launch {
            val r = app.repo.pair(h, p, token, fp)
            busy = false
            r.onSuccess { name -> msg = tr("✓ Emparejado con {0}", name) to C.cyan; act.afterPaired() }
             .onFailure { e -> msg = (e.message ?: tr("Error")) to C.red }
        }
    }

    // Se busca el Mac en la red al abrir: si aparece, ya queda su dirección escrita y solo falta el código.
    androidx.compose.runtime.LaunchedEffect(Unit) {
        if (host.isBlank()) app.repo.discover(null, 5000)?.let { host = it.first; port = it.second.toString(); msg = tr("Encontré tu Mac: {0}. Escanea su código QR para confirmar.", it.first) to C.cyan }
    }
    val scan = rememberLauncherForActivityResult(ScanContract()) { res ->
        val raw = res.contents ?: return@rememberLauncherForActivityResult
        val u = android.net.Uri.parse(raw)
        // Mismo control que un enlace: formato validado y confirmación de la persona antes de enviar nada.
        val link = com.nciautomation.dock.data.PairLink.parse(u.scheme, u.host) { u.getQueryParameter(it) }
        if (link == null) { msg = tr("Ese QR no es de NCI Dock.") to C.red; return@rememberLauncherForActivityResult }
        act.pendingPair = link
    }

    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout).imePadding().verticalScroll(rememberScrollState()).padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Image(painterResource(R.drawable.nci_symbol), contentDescription = "NCI Automation", modifier = Modifier.height(30.dp).width(34.dp))
            Text(" Dock", color = C.text2, fontSize = 24.sp)
            Spacer(Modifier.weight(1f))
            if (app.repo.pairing.load() != null) SecondaryButton(tr("‹ Volver")) { act.go(Screen.Settings) }
        }
        Text(tr("Empareja con tu Mac"), color = C.text, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(tr("En el Mac, abre el menú de NCI Dock (barra superior) › Emparejar dispositivo. Ambos deben estar en la misma red Wi‑Fi."), color = C.text2, fontSize = 16.sp)
        PrimaryButton(tr("Escanear código QR"), Modifier.fillMaxWidth(), enabled = !busy) {
            scan.launch(ScanOptions().setDesiredBarcodeFormats(ScanOptions.QR_CODE).setPrompt(tr("Apunta al QR del Mac")).setBeepEnabled(false).setOrientationLocked(false))
        }
        Text(tr("O con el código manual"), color = C.text3, fontSize = 14.sp, modifier = Modifier.padding(top = 8.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(host, { host = it.trim() }, label = { Text(tr("IP del Mac")) }, singleLine = true, modifier = Modifier.weight(1f),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri))
            OutlinedTextField(port, { port = it.filter(Char::isDigit).take(5) }, label = { Text(tr("Puerto")) }, singleLine = true, modifier = Modifier.width(110.dp),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
        }
        SecondaryButton(tr("Buscar el Mac en la red")) {
            msg = tr("Buscando…") to C.text2
            scope.launch {
                val r = app.repo.discover(null, 5000)
                if (r != null) { host = r.first; port = r.second.toString(); msg = tr("Encontrado: {0}", r.first) to C.cyan }
                else msg = tr("No se encontró. Escribe la IP que muestra el Mac.") to C.amber
            }
        }
        OutlinedTextField(code, { code = it.uppercase().take(19) }, label = { Text(tr("Código (XXXX-XXXX-XXXX-XXXX)")) }, singleLine = true, modifier = Modifier.fillMaxWidth())
        PrimaryButton(tr("Emparejar"), Modifier.fillMaxWidth(), enabled = !busy && host.isNotBlank() && code.length >= 16) {
            doPair(host, port.toIntOrNull() ?: 47420, code, null)
        }
        msg?.let { (t, c) -> Text(t, color = c, fontSize = 16.sp) }
        Text(tr("El código vale 5 minutos y 5 intentos. La conexión es solo local y cifrada; puedes revocar este teléfono desde el Mac."), color = C.text3, fontSize = 13.sp)
    }
}
