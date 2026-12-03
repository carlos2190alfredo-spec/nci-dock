package com.nciautomation.dock

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.os.BatteryManager
import android.os.Build
import android.os.Bundle
import android.view.MotionEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import com.nciautomation.dock.ui.DockRoot
import com.nciautomation.dock.ui.Screen
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

class MainActivity : ComponentActivity() {
    private val app get() = application as DockApp
    var screen by mutableStateOf<Screen>(Screen.Dashboard)
    var dimmed by mutableStateOf(false)
    /** Página visible del tablero (se conserva al volver de Ajustes o de otra app). */
    var page = "inicio"
    /** Ventana emergente: solicitud fijada y las pospuestas con «Más tarde». */
    var popupSelected by mutableStateOf<String?>(null)
    var popupDismissed by mutableStateOf(setOf<String>())
    /** Versión cuyo aviso de actualización se cerró con «Más tarde» (vuelve a salir al abrir la app otra vez). */
    var updateDismissed by mutableStateOf<String?>(null)
    /** Hay una decisión de agente a la vista (el aviso de actualización espera). */
    var decisionShown by mutableStateOf(false)
    private var decisionSeen = false
    private var stoppedAt = 0L

    /**
     * Se llama cuando aparece o desaparece la ventana de decisión. Si el dock vino al frente por ella desde otra app
     * y ya no queda ninguna, se manda el dock atrás: la persona sigue en la app que estaba usando.
     */
    fun onDecisionVisible(v: Boolean) {
        decisionShown = v
        if (v) { decisionSeen = true; return }
        if (decisionSeen && app.returnAfterDecision) { app.returnAfterDecision = false; decisionSeen = false; moveTaskToBack(true) }
        else decisionSeen = false
    }

    override fun onStart() {
        super.onStart()
        // Volver a abrir el dock tras un rato fuera vuelve a mostrar el aviso de actualización.
        if (stoppedAt > 0 && System.currentTimeMillis() - stoppedAt > 30_000L && !app.returnAfterDecision) updateDismissed = null
        app.checkUpdatesNow()
    }

    override fun onStop() {
        super.onStop()
        stoppedAt = System.currentTimeMillis()
        if (!isChangingConfigurations) app.returnAfterDecision = false
    }
    /** Enlace de emparejamiento recibido: no se usa hasta que la persona lo confirma. */
    var pendingPair by mutableStateOf<com.nciautomation.dock.data.PairLink?>(null)
    private var lastTouch = System.currentTimeMillis()
    private var charging = false
    private var currentBrightness = -1f

    private val battery = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            val plugged = i.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0)
            charging = plugged != 0
            applyKeepOn()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (app.repo.pairing.load() == null) screen = Screen.Pairing
        readPairLink(intent)
        if (intent?.getBooleanExtra("demo", false) == true && BuildConfig.DEBUG) {
            screen = Screen.Demo
            intent.getStringExtra("page")?.let { page = it }
        }
        setContent { DockRoot(this, app) }

        // Servicio en primer plano: mantiene la conexión mientras se usa otra app.
        try { startForegroundService(Intent(this, DockService::class.java)) } catch (_: Exception) {}
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        }
        registerReceiver(battery, IntentFilter(Intent.ACTION_BATTERY_CHANGED))

        lifecycleScope.launch { app.settings.state.collect { applyKeepOn(); applyBrightness(animated = true) } }
        lifecycleScope.launch { app.alertPulse.collect { if (it > 0 && System.currentTimeMillis() - it < 5_000) wake() } }
        // Una solicitud nueva despierta la pantalla atenuada.
        lifecycleScope.launch {
            var known = setOf<String>()
            app.repo.snapshot.map { s -> s?.requests?.filter { it.status == "pending" && it.kind != "idle" }?.map { it.id }?.toSet() ?: emptySet() }.distinctUntilChanged().collect { ids ->
                val fresh = ids - known
                known = ids
                popupDismissed = popupDismissed.intersect(ids)
                if (fresh.isNotEmpty()) {
                    wake()
                    if (android.os.Build.VERSION.SDK_INT >= 27) setTurnScreenOn(true) // enciende la pantalla; nunca salta el bloqueo
                    if (app.settings.state.value.vibrate) vibrate()
                }
                // Aviso sonoro breve solo cuando aumenta el número de decisiones (sin repetir ni sonar en bucle).
                if (fresh.isNotEmpty() && app.settings.state.value.chime) {
                    try { android.media.ToneGenerator(android.media.AudioManager.STREAM_NOTIFICATION, 60)
                        .startTone(android.media.ToneGenerator.TONE_PROP_ACK, 180) } catch (_: Exception) {}
                }
            }
        }
        lifecycleScope.launch {
            while (true) {
                delay(15_000)
                val s = app.settings.state.value
                val pending = app.repo.snapshot.value?.requests?.any { it.status == "pending" } == true
                if (!dimmed && s.dimAfterMin > 0 && !pending && page != "control" && page != "apps" && (screen == Screen.Dashboard || screen == Screen.Demo) &&
                    System.currentTimeMillis() - lastTouch > s.dimAfterMin * 60_000L) {
                    dimmed = true; applyBrightness(animated = true)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        readPairLink(intent)
    }

    private fun readPairLink(i: Intent?) {
        val u = i?.data ?: return
        pendingPair = com.nciautomation.dock.data.PairLink.parse(u.scheme, u.host) { u.getQueryParameter(it) }
        i.data = null // no se vuelve a leer al girar la pantalla
    }

    @Suppress("DEPRECATION")
    private fun vibrate() {
        try {
            getSystemService(android.os.Vibrator::class.java)?.vibrate(android.os.VibrationEffect.createWaveform(longArrayOf(0, 120, 90, 120), -1))
        } catch (_: Exception) {}
    }

    override fun onResume() {
        super.onResume()
        app.repo.nudge() // regreso desde Claude/ChatGPT: reconexión inmediata si hacía falta
        applyOrientation()
        hideSystemBars()
    }

    // MIUI vuelve a mostrar las barras tras diálogos o teclado: se ocultan de nuevo al recuperar el foco.
    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && (screen == Screen.Dashboard || screen == Screen.Demo)) hideSystemBars()
    }

    override fun onDestroy() { unregisterReceiver(battery); super.onDestroy() }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        lastTouch = System.currentTimeMillis()
        if (dimmed) { wake(); return true } // el primer toque solo despierta
        return super.dispatchTouchEvent(ev)
    }

    fun wake() { lastTouch = System.currentTimeMillis(); if (dimmed) { dimmed = false; applyBrightness(animated = true) } }

    fun go(s: Screen) { screen = s; applyOrientation() }

    /** Tras emparejar por primera vez se muestran los «Primeros pasos»; después, directo al tablero. */
    fun afterPaired() {
        // Si todo ya está concedido no hay nada que enseñar: directo al tablero.
        val done = app.settings.state.value.setupDone || com.nciautomation.dock.ui.setupPermissionsGranted(this)
        if (done && !app.settings.state.value.setupDone) app.settings.update { it.copy(setupDone = true) }
        go(if (done) Screen.Dashboard else Screen.Setup)
    }

    /**
     * Todas las pantallas siguen la posición real del teléfono, aunque el giro automático de Android esté
     * apagado: en un soporte se puede poner horizontal o vertical sin tocar ajustes.
     */
    private fun applyOrientation() {
        requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_FULL_SENSOR
    }

    private fun hideSystemBars() {
        val c = WindowCompat.getInsetsController(window, window.decorView)
        c.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        c.hide(WindowInsetsCompat.Type.systemBars())
    }

    private fun applyKeepOn() {
        val s = app.settings.state.value
        if (s.alwaysOn || (s.keepOnWhileCharging && charging)) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
    }

    /** Brillo propio de la ventana (no cambia el ajuste del sistema). Transición gradual, sin saltos. */
    private fun applyBrightness(animated: Boolean) {
        val desk = app.settings.state.value.deskBrightness
        // En modo ambiente el reloj debe seguir legible; sin él, la pantalla se oscurece casi del todo.
        val target = if (dimmed) (if (app.settings.state.value.ambient) 0.08f else 0.03f) else desk
        lifecycleScope.launch {
            val from = if (currentBrightness < 0) (if (target < 0) -1f else 0.6f) else currentBrightness
            if (animated && target >= 0 && from >= 0) {
                for (i in 1..12) {
                    setWindowBrightness(from + (target - from) * i / 12f); delay(60)
                }
            }
            setWindowBrightness(target)
        }
    }

    private fun setWindowBrightness(v: Float) {
        currentBrightness = v
        window.attributes = window.attributes.apply {
            screenBrightness = if (v < 0) WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE else v.coerceIn(0.01f, 1f)
        }
    }
}
