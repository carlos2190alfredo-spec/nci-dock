package com.nciautomation.dock.ui

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import com.nciautomation.dock.DockApp
import com.nciautomation.dock.MainActivity
import com.nciautomation.dock.data.PairLink
import com.nciautomation.dock.data.tr
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Confirmación de un enlace de emparejamiento: nada se envía al Mac hasta que la persona acepta. */
@Composable
fun PairLinkDialog(act: MainActivity, app: DockApp, link: PairLink) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val current = remember { app.repo.pairing.load() }
    DockDialog(onDismissRequest = { if (!busy) act.pendingPair = null },
        title = { Text(tr("¿Emparejar con «{0}»?", link.macName)) },
        text = { Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(tr("Dirección: {0}:{1}", link.host, link.port), color = C.text, fontSize = 15.sp)
            Text(tr("Acepta solo si tienes delante el código de emparejamiento en la pantalla de tu Mac."), color = C.text2, fontSize = 14.sp)
            if (current != null) Text(tr("Sustituirá el emparejamiento actual con «{0}».", current.macName), color = C.amber, fontSize = 14.sp)
        } },
        confirmButton = { DialogButton(enabled = !busy, onClick = {
            busy = true
            scope.launch {
                app.repo.pair(link.host, link.port, link.token, link.fingerprint)
                    .onSuccess { name -> act.pendingPair = null; app.repo.showToast(tr("✓ Emparejado con {0}", name), true); act.afterPaired() }
                    .onFailure { e -> busy = false; app.repo.showToast(e.message ?: tr("Error"), false) }
            }
        }) { Text(if (busy) tr("Emparejando…") else tr("Emparejar"), color = C.cyan, fontSize = 17.sp) } },
        dismissButton = { DialogButton(onClick = { if (!busy) act.pendingPair = null }) { Text(tr("Cancelar"), color = C.text2, fontSize = 17.sp) } })
}

@Composable
private fun StepRow(ok: Boolean, title: String, note: String, action: String? = null, onAction: () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().padding(vertical = 5.dp).background(C.surface2, RoundedCornerShape(16.dp)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
        Text(if (ok) "✓" else "○", color = if (ok) C.green else C.amber, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.width(30.dp))
        Column(Modifier.weight(1f)) {
            Text(title, color = C.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
            Text(note, color = C.text2, fontSize = 13.sp)
        }
        if (action != null && !ok) { Spacer(Modifier.width(8.dp)); SecondaryButton(action, compact = true, onClick = onAction) }
    }
}

/** ¿Ya están concedidos los tres permisos de los «Primeros pasos»? Si es así, esa pantalla se salta sola. */
fun setupPermissionsGranted(ctx: android.content.Context): Boolean =
    NotificationManagerCompat.from(ctx).areNotificationsEnabled() && Settings.canDrawOverlays(ctx) &&
        ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)

private fun openNotifSettings(ctx: android.content.Context) = openSafely(ctx,
    Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, ctx.packageName))
private fun openOverlaySettings(ctx: android.content.Context) = openSafely(ctx,
    Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:" + ctx.packageName)))
/** Pide la exención con el diálogo directo del sistema (un toque en «Permitir»); si el equipo no lo admite, abre la lista. */
private fun openBatterySettings(ctx: android.content.Context) {
    val direct = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:" + ctx.packageName))
    if (!openSafely(ctx, direct)) openSafely(ctx, Intent(Settings.ACTION_IGNORE_BATTERY_OPTIMIZATION_SETTINGS))
}
/** En Xiaomi abre directamente los permisos de la app («Inicio automático», ventanas emergentes); si no, los datos de la app. */
private fun openMiuiPermissions(ctx: android.content.Context) {
    val miui = Intent("miui.intent.action.APP_PERM_EDITOR").setClassName("com.miui.securitycenter", "com.miui.permcenter.permissions.PermissionsEditorActivity")
        .putExtra("extra_pkgname", ctx.packageName)
    if (!openSafely(ctx, miui)) openSafely(ctx, Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:" + ctx.packageName)))
}
private fun openSafely(ctx: android.content.Context, i: Intent): Boolean =
    try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); true } catch (_: Exception) { false }

/** «Primeros pasos»: lo que hay que conceder una vez para que el dock funcione bien. Cada paso abre su pantalla del sistema. */
@Composable
fun SetupScreen(act: MainActivity, app: DockApp) {
    val ctx = LocalContext.current
    val s by app.settings.state.collectAsState()
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { while (true) { delay(1000); tick++ } } // al volver de la pantalla del sistema se actualiza solo
    val notif = remember(tick) { NotificationManagerCompat.from(ctx).areNotificationsEnabled() }
    val overlay = remember(tick) { Settings.canDrawOverlays(ctx) }
    val battery = remember(tick) { ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName) }
    var city by remember { mutableStateOf(s.city) }
    var cityMsg by remember { mutableStateOf<String?>(null) }
    var guided by remember { mutableStateOf(false) }
    val missing = !notif || !overlay || !battery
    fun openNext() {
        when { !overlay -> openOverlaySettings(ctx); !battery -> openBatterySettings(ctx); !notif -> openNotifSettings(ctx); else -> guided = false }
    }
    // Modo guiado: al volver de cada pantalla del sistema con el permiso concedido, se abre la siguiente sola.
    LaunchedEffect(guided, notif, overlay, battery) { if (guided) { delay(500); openNext() } }

    LazyColumn(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.displayCutout).imePadding().padding(horizontal = 14.dp)) {
        item {
            Text(tr("Primeros pasos"), color = C.text, fontSize = 26.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.padding(top = 16.dp))
            Text(tr("Cuatro ajustes que se hacen una sola vez para que los avisos lleguen aunque haya otra app delante y el dock no se cierre."), color = C.text2, fontSize = 15.sp, modifier = Modifier.padding(vertical = 8.dp))
        }
        if (missing) item {
            PrimaryButton(tr("Conceder lo que falta"), Modifier.fillMaxWidth().padding(vertical = 6.dp), color = C.cyan) { guided = true; openNext() }
        }
        item { StepRow(notif, tr("Avisos del dock"), tr("Para recibir las decisiones de tus agentes y los temporizadores."), tr("Permitir")) {
            openNotifSettings(ctx) } }
        item { StepRow(overlay, tr("Mostrar sobre otras apps"), tr("Trae el dock al frente cuando un agente necesita tu permiso."), tr("Permitir")) {
            openOverlaySettings(ctx) } }
        item { StepRow(battery, tr("Sin restricciones de batería"), tr("Evita que Android cierre el dock en segundo plano. Elige «Sin restricciones» para NCI Dock."), tr("Abrir")) {
            openBatterySettings(ctx) } }
        item {
            Column(Modifier.fillMaxWidth().padding(vertical = 5.dp).background(C.surface2, RoundedCornerShape(16.dp)).padding(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(if (s.city.isNotBlank() && s.weatherEnabled) "✓" else "○", color = if (s.city.isNotBlank() && s.weatherEnabled) C.green else C.amber, fontSize = 22.sp, fontWeight = FontWeight.ExtraBold, modifier = Modifier.width(30.dp))
                    Column {
                        Text(tr("Clima de tu ciudad"), color = C.text, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        Text(if (!s.weatherEnabled) tr("Apagado. Se puede activar en Ajustes › Clima.") else if (s.city.isNotBlank()) tr("Ciudad: {0}", s.city) else tr("Escribe tu ciudad. Es opcional."), color = C.text2, fontSize = 13.sp)
                    }
                }
                Row(Modifier.padding(top = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(city, { city = it }, label = { Text(tr("Ciudad")) }, singleLine = true, modifier = Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    SecondaryButton(tr("Guardar")) {
                        cityMsg = tr("Buscando…")
                        app.settings.update { it.copy(weatherEnabled = true) }
                        app.weather.setCity(city) { ok -> cityMsg = if (ok) tr("Ciudad actualizada") else tr("No se encontró la ciudad o no hay Internet") }
                    }
                }
                cityMsg?.let { Text(it, color = C.text3, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp)) }
                if (s.weatherEnabled) SecondaryButton(tr("No quiero clima"), Modifier.padding(top = 6.dp), compact = true) { app.settings.update { it.copy(weatherEnabled = false) } }
            }
        }
        if (Build.MANUFACTURER.equals("xiaomi", true) || Build.MANUFACTURER.equals("redmi", true) || Build.MANUFACTURER.equals("poco", true)) item {
            StepRow(false, tr("Xiaomi: inicio automático"), tr("Activa «Inicio automático» y «Mostrar ventanas emergentes en segundo plano» para NCI Dock."), tr("Abrir"), onAction = { openMiuiPermissions(ctx) })
        }
        item {
            Text(tr("Consejo: déjalo en un soporte conectado al cargador; la pantalla se mantiene encendida y se atenúa sola."), color = C.text3, fontSize = 13.sp, modifier = Modifier.padding(vertical = 6.dp))
            PrimaryButton(tr("Listo"), Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 24.dp), color = C.cyan) {
                app.settings.update { it.copy(setupDone = true) }; act.go(Screen.Dashboard)
            }
        }
    }
}
