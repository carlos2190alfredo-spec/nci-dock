package com.nciautomation.dock.notif

import android.app.ActivityManager
import android.app.Notification
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import com.nciautomation.dock.DockApp
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

data class DockNotif(
    val key: String,
    val pkg: String,
    val appLabel: String,
    val title: String,
    val text: String,
    val postedAt: Long,
    val count: Int,
    val isPrivate: Boolean,         // visibilidad privada/secreta declarada por la app
    val contentIntent: PendingIntent?,
)

/** Avisos de las apps elegidas. Nada se guarda en disco ni se envía fuera del teléfono. */
object NotifStore {
    private val _items = MutableStateFlow<List<DockNotif>>(emptyList())
    val items: StateFlow<List<DockNotif>> = _items.asStateFlow()
    private val _connected = MutableStateFlow(false)
    val listenerConnected: StateFlow<Boolean> = _connected.asStateFlow()

    fun setConnected(v: Boolean) { _connected.value = v }

    fun replaceAll(list: List<DockNotif>) { _items.value = list.sortedByDescending { it.postedAt }.take(30) }

    fun upsert(n: DockNotif) {
        val cur = _items.value.toMutableList()
        // Agrupa duplicados: misma app y mismo título => una tarjeta con contador.
        val i = cur.indexOfFirst { it.key == n.key || (it.pkg == n.pkg && it.title == n.title) }
        if (i >= 0) {
            val old = cur.removeAt(i)
            cur.add(0, n.copy(count = if (old.text == n.text && old.key == n.key) old.count else old.count + 1))
        } else cur.add(0, n)
        _items.value = cur.take(30)
    }

    fun remove(key: String) { _items.value = _items.value.filterNot { it.key == key } }

    /** Android ≤ 10 en dispositivos de poca RAM no permite este servicio (documentación de NotificationListenerService). */
    fun blockedByLowRam(ctx: Context): Boolean {
        val am = ctx.getSystemService(Context.ACTIVITY_SERVICE) as ActivityManager
        return am.isLowRamDevice && android.os.Build.VERSION.SDK_INT <= 29
    }

    /** Variante «sideload»: el servicio no se declara (ver app/src/sideload/AndroidManifest.xml). */
    val available get() = com.nciautomation.dock.BuildConfig.NOTIF_LISTENER

    fun permissionGranted(ctx: Context): Boolean {
        if (!available) return false
        val flat = Settings.Secure.getString(ctx.contentResolver, "enabled_notification_listeners") ?: return false
        val me = ComponentName(ctx, DockNotificationListener::class.java).flattenToString()
        return flat.split(':').any { it == me }
    }
}

class DockNotificationListener : NotificationListenerService() {
    private val selected get() = (application as DockApp).settings.state.value.notifApps

    override fun onListenerConnected() {
        NotifStore.setConnected(true)
        try { NotifStore.replaceAll(activeNotifications.orEmpty().mapNotNull { map(it) }) } catch (_: Exception) {}
    }

    override fun onListenerDisconnected() { NotifStore.setConnected(false) }

    override fun onNotificationPosted(sbn: StatusBarNotification) { map(sbn)?.let { NotifStore.upsert(it) } }

    override fun onNotificationRemoved(sbn: StatusBarNotification) { NotifStore.remove(sbn.key) }

    private fun map(sbn: StatusBarNotification): DockNotif? {
        if (sbn.packageName == packageName || sbn.packageName !in selected) return null
        val n = sbn.notification
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return null
        if (n.flags and Notification.FLAG_ONGOING_EVENT != 0) return null
        val ex = n.extras
        val label = try { packageManager.getApplicationLabel(packageManager.getApplicationInfo(sbn.packageName, 0)).toString() } catch (_: Exception) { sbn.packageName }
        val isPrivate = n.visibility == Notification.VISIBILITY_PRIVATE || n.visibility == Notification.VISIBILITY_SECRET
        return DockNotif(
            key = sbn.key, pkg = sbn.packageName, appLabel = label,
            title = ex.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.take(80) ?: label,
            text = (ex.getCharSequence(Notification.EXTRA_BIG_TEXT) ?: ex.getCharSequence(Notification.EXTRA_TEXT))?.toString()?.take(240) ?: "",
            postedAt = sbn.postTime, count = 1, isPrivate = isPrivate, contentIntent = n.contentIntent,
        )
    }
}
