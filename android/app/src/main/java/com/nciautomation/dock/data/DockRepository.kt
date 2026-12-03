package com.nciautomation.dock.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.SystemClock
import androidx.compose.ui.graphics.asImageBitmap
import com.nciautomation.dock.net.FramedSocket
import com.nciautomation.dock.net.LanScan
import com.nciautomation.dock.net.LaunchableApp
import com.nciautomation.dock.net.RunningApp
import android.util.Log
import com.nciautomation.dock.net.ClientCommand
import com.nciautomation.dock.net.DecisionRecord
import com.nciautomation.dock.BuildConfig
import com.nciautomation.dock.net.DockHandshake
import com.nciautomation.dock.net.DockSnapshot
import com.nciautomation.dock.net.PairException
import com.nciautomation.dock.net.ProcessUsage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlin.coroutines.resume
import kotlin.math.min
import kotlin.random.Random

enum class Link { UNPAIRED, CONNECTING, CONNECTED, MAC_SLEEPING, NO_WIFI, UNREACHABLE, REVOKED, EXPIRED }

data class ConnState(
    val link: Link = Link.UNPAIRED,
    val detail: String = "",
    val lastSnapshotAt: Long = 0,      // reloj local del teléfono
    val clockOffsetSec: Double = 0.0,  // serverTime - hora local (para cuentas regresivas)
    val retryInSec: Int = 0,
    val via: String = "",              // usb | wifi | bluetooth
    val latencyMs: Int = -1,           // ida y vuelta medida con ping
)

/** Datos para la pantalla de diagnóstico. Solo viven en memoria. */
data class Diagnostics(val lastError: String? = null, val lastErrorAt: Long = 0, val connectedSince: Long = 0, val connections: Int = 0)

data class Toast(val text: String, val ok: Boolean, val at: Long = System.currentTimeMillis())

/** Estado central del dock. Un único hilo de conexión con reintentos progresivos. */
class DockRepository(private val ctx: Context, private val settings: SettingsStore) {
    private val tag = "NCIDock"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val pairing = PairingStore(ctx)

    private val _conn = MutableStateFlow(ConnState(if (pairing.load() == null) Link.UNPAIRED else Link.CONNECTING))
    val conn: StateFlow<ConnState> = _conn.asStateFlow()
    private val _snapshot = MutableStateFlow<DockSnapshot?>(null)
    val snapshot: StateFlow<DockSnapshot?> = _snapshot.asStateFlow()
    private val _processes = MutableStateFlow<List<ProcessUsage>?>(null)
    val processes: StateFlow<List<ProcessUsage>?> = _processes.asStateFlow()
    private val _toast = MutableStateFlow<Toast?>(null)
    val toast: StateFlow<Toast?> = _toast.asStateFlow()

    private val _history = MutableStateFlow<List<DecisionRecord>?>(null)
    val history: StateFlow<List<DecisionRecord>?> = _history.asStateFlow()
    private val _diag = MutableStateFlow(Diagnostics())
    val diagnostics: StateFlow<Diagnostics> = _diag.asStateFlow()
    private fun noteError(text: String) = _diag.update { it.copy(lastError = text, lastErrorAt = System.currentTimeMillis()) }
    fun requestHistory() { _history.value = null; if (_conn.value.link == Link.CONNECTED) outbox.trySend(ClientCommand("history")) }
    private val _apps = MutableStateFlow<List<RunningApp>?>(null)
    val apps: StateFlow<List<RunningApp>?> = _apps.asStateFlow()
    private val _installed = MutableStateFlow<List<LaunchableApp>?>(null)
    val installed: StateFlow<List<LaunchableApp>?> = _installed.asStateFlow()
    /** Iconos ya recibidos, por identificador de app. */
    val icons = java.util.concurrent.ConcurrentHashMap<String, androidx.compose.ui.graphics.ImageBitmap>()

    @Volatile private var pingSentAt = 0L
    @Volatile private var latency = -1
    @Volatile private var usbBlockedUntil = 0L
    @Volatile private var trustExpired = false
    private var moveX = 0.0
    private var moveY = 0.0
    private var moveOp = "move"
    private var moveJob: Job? = null

    private var loop: Job? = null
    private val outbox = Channel<ClientCommand>(256)
    private var session: DockHandshake.Session? = null
    @Volatile private var wake = Channel<Unit>(Channel.CONFLATED)
    @Volatile private var networkOk = true
    /** Se activa al entrar en otra red o cambiar de IP: se busca el Mac sin esperar. */
    @Volatile private var freshNetwork = true
    private var lastScanAt = 0L

    fun start() {
        if (loop?.isActive == true) return
        watchNetwork()
        loop = scope.launch { runLoop() }
    }

    fun nudge() { wake.trySend(Unit) }

    fun send(cmd: ClientCommand): Boolean {
        if (_conn.value.link != Link.CONNECTED) {
            _toast.value = Toast(tr("Sin conexión con el Mac: no se envió"), false)
            return false
        }
        return outbox.trySend(cmd).isSuccess
    }

    fun showToast(t: String, ok: Boolean) { _toast.value = Toast(t, ok) }

    /** [found]: dirección recién descubierta; solo se guarda si demuestra ser el Mac emparejado.
     *  [saved]: la última dirección Wi‑Fi conocida; si falla, se busca el Mac en la red actual. */
    private data class Route(val via: String, val found: Pair<String, Int>? = null, val saved: Boolean = false, val open: () -> FramedSocket)

    /** Orden de preferencia: cable, Wi‑Fi y Bluetooth. */
    private fun routes(p: Pairing): List<Route> {
        val cfg = settings.state.value
        return buildList {
            if (cfg.useUsb && SystemClock.elapsedRealtime() >= usbBlockedUntil)
                add(Route("usb") { FramedSocket.tcp("127.0.0.1", p.port, 500) })
            if (networkOk) add(Route("wifi", saved = true) { FramedSocket.tcp(p.host, p.port, 2500) })
            if (cfg.useBluetooth && BluetoothTransport.ready(ctx)) add(Route("bluetooth") { BluetoothTransport.open(ctx, cfg.btAddress, p.macName) })
        }
    }

    private suspend fun runLoop() {
        var attempt = 0
        while (scope.isActive) {
            val p = pairing.load()
            if (p == null) {
                _conn.update { it.copy(link = Link.UNPAIRED, detail = "") }
                wake.receive(); continue
            }
            if (_conn.value.link != Link.MAC_SLEEPING && _conn.value.link != Link.EXPIRED) _conn.update { it.copy(link = Link.CONNECTING, detail = p.host, retryInSec = 0) }
            trustExpired = false
            if (freshNetwork) { freshNetwork = false; attempt = 0; lastScanAt = 0 }
            var connected = false
            var revoked = false
            val queue = ArrayDeque(routes(p))
            while (queue.isNotEmpty()) {
                val route = queue.removeFirst()
                var opened = false
                try {
                    val socket = route.open()
                    connectOnce(socket, route.via, p.deviceId, p.deviceKey,
                        onAuthentic = { route.found?.let { pairing.updateHost(it.first, it.second) } }) { opened = true; connected = true }
                } catch (e: PairException) {
                    Log.i(tag, "rechazado por ${route.via}: ${e.code}")
                    noteError(tr("{0}: rechazado ({1})", route.via, e.code))
                    // Un equipo recién descubierto que no nos conoce no es nuestro Mac: se ignora.
                    if (e.code == "revoked" && route.found == null) {
                        _conn.update { it.copy(link = Link.REVOKED, detail = e.message ?: "") }
                        _snapshot.value = null; revoked = true
                    }
                } catch (e: SecurityException) {
                    Log.i(tag, "sin permiso para ${route.via}")
                    noteError(tr("{0}: sin permiso en el teléfono", route.via))
                } catch (e: Exception) {
                    Log.i(tag, "${route.via} no disponible: ${e.javaClass.simpleName}")
                    // Que no haya cable es lo normal: no debe tapar el motivo real de un corte.
                    if (route.via != "usb" || opened) noteError("${route.via}: ${e.javaClass.simpleName}" + if (opened) tr(" (conexión cortada)") else "")
                }
                session = null
                // Un cable que abre pero no completa la sesión se aparta un rato para no bloquear el Wi‑Fi.
                if (route.via == "usb" && !opened) usbBlockedUntil = SystemClock.elapsedRealtime() + 8_000
                if (revoked || opened || trustExpired) break
                // La dirección guardada no responde (otra Wi‑Fi o IP nueva): buscar el Mac antes de probar Bluetooth.
                if (route.saved && attempt % 2 == 0) {
                    findMac(p).asReversed().forEach { f ->
                        queue.addFirst(Route("wifi", found = f) { FramedSocket.tcp(f.first, f.second, 2500) })
                    }
                }
            }
            if (revoked) { wake.receive(); continue }
            // Permiso vencido: se reintenta cada 5 s para volver en cuanto se autorice en el Mac.
            if (trustExpired) { attempt = 0; withTimeoutOrNull(5_000) { wake.receive() }; continue }
            if (connected) { attempt = 0; withTimeoutOrNull(600) { wake.receive() }; continue }
            attempt++
            val sleeping = _conn.value.link == Link.MAC_SLEEPING
            // Espera progresiva 1, 2, 4, 8 s: reconexión rápida sin martillar la red ni la batería.
            val backoff = min(8, (1 shl min(attempt - 1, 3))) + Random.nextInt(0, 2)
            if (!sleeping) _conn.update {
                it.copy(link = if (networkOk) Link.UNREACHABLE else Link.NO_WIFI, detail = tr("Reintento en {0} s", backoff), retryInSec = backoff)
            }
            withTimeoutOrNull(backoff * 1000L) { wake.receive() }
        }
    }

    private suspend fun connectOnce(socket: FramedSocket, via: String, id: String, dk: ByteArray,
                                    onAuthentic: () -> Unit, onReady: () -> Unit) = withContext(Dispatchers.IO) {
        // Vigilante: si no llega nada en 12 s (también durante el saludo) se cierra el canal.
        val watchdog = scope.launch {
            while (isActive) {
                delay(2_000)
                if (SystemClock.elapsedRealtime() - socket.lastRx > 12_000) { socket.close(); break }
            }
        }
        try {
            val s = DockHandshake.open(socket, id, dk)
            session = s
            try {
                while (outbox.tryReceive().isSuccess) { /* órdenes de una sesión anterior: se descartan */ }
                latency = -1
                s.send(ClientCommand("snapshot", appVersion = BuildConfig.VERSION_NAME, lang = I18n.code)) // instantánea fresca antes de mostrar valores como vigentes
                // Un único escritor: el contador de cifrado exige que sellar y enviar vayan en orden.
                val writer = launch { while (isActive) s.send(outbox.receive()) }
                val pinger = launch {
                    var n = 0
                    while (isActive) {
                        delay(if (n < 2) 800 else 4_000)
                        pingSentAt = SystemClock.elapsedRealtime(); outbox.trySend(ClientCommand("ping"))
                        n++
                        // Con Wi‑Fi o Bluetooth, comprobar si ya hay cable y cambiar a él.
                        if (via != "usb" && n % 2 == 0 && settings.state.value.useUsb && SystemClock.elapsedRealtime() >= usbBlockedUntil && usbAvailable()) s.close()
                    }
                }
                try {
                    var authentic = false
                    while (isActive) {
                        val m = s.receive()
                        // Haber descifrado una trama prueba que al otro lado está el Mac emparejado.
                        if (!authentic) { authentic = true; onAuthentic() }
                        when (m.type) {
                            "history" -> _history.value = m.history.orEmpty()
                            "snapshot" -> m.snapshot?.let { snap ->
                                if (_conn.value.link != Link.CONNECTED) _diag.update { it.copy(connectedSince = System.currentTimeMillis(), connections = it.connections + 1) }
                                onReady()
                                _snapshot.value = snap
                                _conn.value = ConnState(Link.CONNECTED, snap.macName, System.currentTimeMillis(),
                                    snap.serverTime - System.currentTimeMillis() / 1000.0, via = via, latencyMs = latency)
                            }
                            "pong" -> if (pingSentAt > 0) {
                                latency = (SystemClock.elapsedRealtime() - pingSentAt).toInt(); pingSentAt = 0
                                _conn.update { it.copy(latencyMs = latency) }
                            }
                            "processes" -> _processes.value = m.processes
                            "apps" -> m.apps?.let { list ->
                                list.forEach { a -> a.icon?.let { b64 -> decodeIcon(b64)?.let { icons[a.key] = it } } }
                                _apps.value = list.map { it.copy(icon = null) }
                            }
                            "installed" -> m.installed?.let { list ->
                                var added = 0
                                list.forEach { a -> a.icon?.let { b64 -> decodeIcon(b64)?.let { icons[a.key] = it; added++ } } }
                                _installed.value = list.map { it.copy(icon = null) }
                                // Los iconos llegan por tandas: se pide la siguiente mientras falten y sigan llegando.
                                if (added > 0 && list.any { !icons.containsKey(it.key) }) requestInstalled()
                            }
                            "ack" -> _toast.value = Toast(m.message ?: "", m.ok == true)
                            "expired" -> {
                                trustExpired = true
                                _snapshot.value = null; _apps.value = null; _installed.value = null; _processes.value = null; _history.value = null
                                _conn.value = ConnState(Link.EXPIRED, m.message ?: "")
                                s.close()
                            }
                            "sleeping" -> _conn.update { it.copy(link = Link.MAC_SLEEPING, detail = tr("El Mac entró en reposo")) }
                        }
                    }
                } finally { writer.cancel(); pinger.cancel() }
            } finally { s.close() }
        } finally { watchdog.cancel(); socket.close() }
    }

    private fun usbAvailable(): Boolean = try {
        java.net.Socket().use { it.connect(java.net.InetSocketAddress("127.0.0.1", pairing.load()?.port ?: 47420), 300) }
        true
    } catch (_: Exception) { false }

    private fun decodeIcon(b64: String): androidx.compose.ui.graphics.ImageBitmap? = try {
        val d = android.util.Base64.decode(b64, android.util.Base64.DEFAULT)
        android.graphics.BitmapFactory.decodeByteArray(d, 0, d.size)?.asImageBitmap()
    } catch (_: Exception) { null }

    /** Vuelve a elegir el mejor medio (p. ej., tras cambiar los ajustes de conexión). */
    fun reconnect() { usbBlockedUntil = 0; session?.close(); nudge() }

    fun requestApps() {
        if (_conn.value.link == Link.CONNECTED) outbox.trySend(ClientCommand("apps", known = icons.keys.toList()))
    }

    fun requestInstalled() {
        if (_conn.value.link == Link.CONNECTED) outbox.trySend(ClientCommand("installed", known = icons.keys.toList()))
    }

    /** Movimiento del trackpad: se acumula y se envía como máximo cada 16 ms. */
    @Synchronized fun pointer(op: String, dx: Double, dy: Double) {
        if (op != moveOp) { flushPointer(); moveOp = op }
        moveX += dx; moveY += dy
        if (moveJob?.isActive != true) moveJob = scope.launch { delay(16); flushPointer() }
    }

    @Synchronized fun flushPointer() {
        if (moveX == 0.0 && moveY == 0.0) return
        // El Mac desplaza en píxeles enteros: se envía la parte entera y la fracción espera al siguiente envío,
        // así los gestos lentos no se pierden por redondeo.
        val (sx, rx) = if (moveOp == "scroll") wholeAndRest(moveX) else moveX to 0.0
        val (sy, ry) = if (moveOp == "scroll") wholeAndRest(moveY) else moveY to 0.0
        if ((sx != 0.0 || sy != 0.0) && _conn.value.link == Link.CONNECTED) outbox.trySend(ClientCommand("remote", op = moveOp, dx = sx, dy = sy))
        moveX = rx; moveY = ry
    }

    fun requestProcesses() { _processes.value = null; send(ClientCommand("processes")) }

    /** Direcciones donde puede estar el Mac en la red actual: Bonjour y, si no responde, la subred. */
    private suspend fun findMac(p: Pairing): List<Pair<String, Int>> {
        val saved = p.host to p.port
        val announced = discoverAll(p.macName).filter { it != saved }
        if (announced.isNotEmpty()) return announced
        // La exploración se limita a una vez por minuto (y al cambiar de red) para cuidar la batería.
        val now = SystemClock.elapsedRealtime()
        if (!networkOk || (lastScanAt != 0L && now - lastScanAt < 60_000)) return emptyList()
        lastScanAt = now
        val own = lanAddress() ?: return emptyList()
        val hits = LanScan.open(LanScan.hosts(own), p.port).filter { it != p.host }
        Log.i(tag, "exploración de la red: ${hits.size} candidato(s)")
        return hits.take(4).map { it to p.port }
    }

    @Suppress("DEPRECATION")
    fun lanAddress(): String? {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        return cm.allNetworks.filter { n ->
            cm.getNetworkCapabilities(n)?.let {
                it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
            } == true
        }.flatMap { cm.getLinkProperties(it)?.linkAddresses.orEmpty() }
            .map { it.address }.firstOrNull { it is java.net.Inet4Address && it.isSiteLocalAddress }?.hostAddress
    }

    suspend fun discover(preferName: String? = null, timeoutMs: Long = 4000): Pair<String, Int>? =
        discoverAll(preferName, timeoutMs).firstOrNull()

    /** Busca `_ncidock._tcp` durante unos segundos. El servicio con el nombre del Mac emparejado va primero. */
    private suspend fun discoverAll(preferName: String?, timeoutMs: Long = 4000): List<Pair<String, Int>> = withContext(Dispatchers.Main) {
        val nsd = ctx.getSystemService(Context.NSD_SERVICE) as NsdManager
        val found = Channel<NsdServiceInfo>(Channel.UNLIMITED)
        val listener = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onStartDiscoveryFailed(t: String, e: Int) {}
            override fun onStopDiscoveryFailed(t: String, e: Int) {}
            override fun onServiceLost(s: NsdServiceInfo) {}
            override fun onServiceFound(s: NsdServiceInfo) { found.trySend(s) }
        }
        try { nsd.discoverServices("_ncidock._tcp", NsdManager.PROTOCOL_DNS_SD, listener) } catch (e: Exception) { return@withContext emptyList() }
        // La lista vive fuera del plazo: lo encontrado no se pierde cuando se agota el tiempo.
        val results = mutableListOf<Pair<String, Int>>()
        try {
            withTimeoutOrNull(timeoutMs) {
                while (true) {
                    val svc = found.receive()
                    val r = resolve(nsd, svc) ?: continue
                    if (preferName == null || svc.serviceName == preferName) { results.add(0, r); break }
                    results.add(r)
                }
            }
        } finally { try { nsd.stopServiceDiscovery(listener) } catch (_: Exception) {} }
        results.distinct()
    }

    @Suppress("DEPRECATION")
    private suspend fun resolve(nsd: NsdManager, s: NsdServiceInfo): Pair<String, Int>? = suspendCancellableCoroutine { c ->
        nsd.resolveService(s, object : NsdManager.ResolveListener {
            override fun onResolveFailed(si: NsdServiceInfo, e: Int) { if (c.isActive) c.resume(null) }
            override fun onServiceResolved(si: NsdServiceInfo) {
                val h = si.host?.hostAddress
                if (c.isActive) c.resume(if (h != null && !h.contains(':')) h to si.port else null)
            }
        })
    }

    private fun watchNetwork() {
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val req = NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET).build()
        networkOk = cm.activeNetwork?.let { cm.getNetworkCapabilities(it) }?.let {
            it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) || it.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
        } ?: (Build.FINGERPRINT.contains("generic")) // el emulador usa una red virtual
        cm.registerNetworkCallback(req, object : ConnectivityManager.NetworkCallback() {
            private val up = mutableSetOf<Network>()
            private val addresses = mutableMapOf<Network, String>()
            override fun onAvailable(n: Network) { up.add(n); networkOk = true; freshNetwork = true; nudge() }
            override fun onLinkPropertiesChanged(n: Network, lp: android.net.LinkProperties) {
                val now = lp.linkAddresses.map { it.address }.filterIsInstance<java.net.Inet4Address>().joinToString { it.hostAddress ?: "" }
                val before = addresses.put(n, now)
                if (before != null && before != now) { freshNetwork = true; nudge() }
            }
            override fun onLost(n: Network) {
                up.remove(n); addresses.remove(n)
                // Al saltar de una Wi‑Fi a otra, la nueva puede avisar antes de que se pierda la anterior.
                networkOk = up.isNotEmpty()
                // Solo se corta si la sesión iba por Wi‑Fi: el cable y Bluetooth siguen funcionando.
                if (_conn.value.via == "wifi") session?.close()
                nudge()
            }
        })
    }

    // MARK: emparejamiento

    suspend fun pair(host: String, port: Int, token: ByteArray, fingerprint: String?): Result<String> = withContext(Dispatchers.IO) {
        try {
            val r = DockHandshake.pair(host, port, token, fingerprint, "NCI Dock · ${Build.MODEL}", "${Build.MANUFACTURER} ${Build.MODEL} · Android ${Build.VERSION.RELEASE}")
            pairing.save(Pairing(r.deviceId, r.deviceKey, host, port, r.macName, r.fingerprint))
            _conn.value = ConnState(Link.CONNECTING, host)
            nudge()
            Result.success(r.macName)
        } catch (e: PairException) {
            Result.failure(Exception(e.message))
        } catch (e: java.net.SocketTimeoutException) {
            Result.failure(Exception(tr("El Mac no respondió en {0}:{1}. ¿Mismo Wi‑Fi?", host, port)))
        } catch (e: java.net.ConnectException) {
            Result.failure(Exception(tr("No se pudo conectar a {0}:{1}. ¿Está abierto NCI Dock en el Mac?", host, port)))
        } catch (e: Exception) {
            Result.failure(Exception(tr("Emparejamiento fallido ({0})", e.javaClass.simpleName)))
        }
    }

    fun unpair() {
        pairing.clear()
        session?.close()
        _history.value = null
        _snapshot.value = null
        _conn.value = ConnState(Link.UNPAIRED)
        nudge()
    }
}

/** Parte entera (hacia cero) y resto de un desplazamiento. */
internal fun wholeAndRest(v: Double): Pair<Double, Double> { val w = kotlin.math.truncate(v); return w to (v - w) }
