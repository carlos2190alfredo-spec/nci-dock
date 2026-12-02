package com.nciautomation.dock.kiosk

import com.nciautomation.dock.data.tr
import android.app.Activity
import android.app.ActivityManager
import android.app.admin.DeviceAdminReceiver
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.provider.Settings
import android.view.inputmethod.InputMethodManager

class DockAdminReceiver : DeviceAdminReceiver()

/**
 * Tres modos progresivos:
 *  1. test     — app normal.
 *  2. desktop  — se habilita el alias HOME; el usuario elige NCI Dock como pantalla de inicio.
 *  3. kiosk    — con propietario de dispositivo (dpm set-device-owner): lock task con lista de apps
 *                permitidas. Sin propietario, se usa «fijar pantalla» de Android (requiere confirmación).
 */
object Kiosk {
    val HOME_ALIAS = "com.nciautomation.dock.HomeAlias"

    /** Apps que pueden abrirse dentro del modo quiosco (si están instaladas). */
    val ALLOWED = listOf(
        "com.anthropic.claude",        // Claude (Android)
        "com.openai.chatgpt",          // ChatGPT / Codex (Android)
        "com.android.settings",
    )

    fun admin(ctx: Context) = ComponentName(ctx, DockAdminReceiver::class.java)
    fun dpm(ctx: Context) = ctx.getSystemService(DevicePolicyManager::class.java)
    fun isDeviceOwner(ctx: Context) = dpm(ctx).isDeviceOwnerApp(ctx.packageName)

    fun setHomeAlias(ctx: Context, enabled: Boolean) {
        ctx.packageManager.setComponentEnabledSetting(
            ComponentName(ctx.packageName, HOME_ALIAS),
            if (enabled) PackageManager.COMPONENT_ENABLED_STATE_ENABLED else PackageManager.COMPONENT_ENABLED_STATE_DISABLED,
            PackageManager.DONT_KILL_APP)
    }

    fun homeAliasEnabled(ctx: Context) = ctx.packageManager.getComponentEnabledSetting(ComponentName(ctx.packageName, HOME_ALIAS)) ==
        PackageManager.COMPONENT_ENABLED_STATE_ENABLED

    fun openHomeSettings(a: Activity) {
        try { a.startActivity(Intent(Settings.ACTION_HOME_SETTINGS)) } catch (_: Exception) {
            a.startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    fun isDefaultHome(ctx: Context): Boolean {
        val r = ctx.packageManager.resolveActivity(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME), PackageManager.MATCH_DEFAULT_ONLY)
        return r?.activityInfo?.packageName == ctx.packageName
    }

    /** Incluye el teclado activo para poder contestar en Claude/ChatGPT dentro del quiosco. */
    fun allowedPackages(ctx: Context): Array<String> {
        val ime = Settings.Secure.getString(ctx.contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)?.substringBefore('/')
        val enabledImes = ctx.getSystemService(InputMethodManager::class.java).enabledInputMethodList.map { it.packageName }
        return (listOf(ctx.packageName) + ALLOWED + listOfNotNull(ime) + enabledImes).distinct()
            .filter { pkg -> pkg == ctx.packageName || runCatching { ctx.packageManager.getPackageInfo(pkg, 0) }.isSuccess }
            .toTypedArray()
    }

    fun enterKiosk(a: Activity): String {
        if (isDeviceOwner(a)) {
            val d = dpm(a); val adm = admin(a)
            d.setLockTaskPackages(adm, allowedPackages(a))
            if (android.os.Build.VERSION.SDK_INT >= 28) {
                d.setLockTaskFeatures(adm, DevicePolicyManager.LOCK_TASK_FEATURE_HOME or
                    DevicePolicyManager.LOCK_TASK_FEATURE_NOTIFICATIONS or
                    DevicePolicyManager.LOCK_TASK_FEATURE_SYSTEM_INFO or
                    DevicePolicyManager.LOCK_TASK_FEATURE_GLOBAL_ACTIONS)
            }
            val home = IntentFilter(Intent.ACTION_MAIN).apply { addCategory(Intent.CATEGORY_HOME); addCategory(Intent.CATEGORY_DEFAULT) }
            d.addPersistentPreferredActivity(adm, home, ComponentName(a.packageName, HOME_ALIAS))
            setHomeAlias(a, true)
            a.startLockTask()
            return tr("Quiosco administrado activo")
        }
        // Sin propietario: fijación de pantalla estándar (Android pide confirmación).
        a.startLockTask()
        return tr("Pantalla fijada. Para salir: mantén Atrás + Recientes, o usa Mantenimiento.")
    }

    fun exitKiosk(a: Activity) {
        try { a.stopLockTask() } catch (_: Exception) {}
        if (isDeviceOwner(a)) {
            dpm(a).clearPackagePersistentPreferredActivities(admin(a), a.packageName)
        }
    }

    /** Quita el rol de propietario sin borrar el teléfono (salida de recuperación). */
    fun releaseDeviceOwner(a: Activity) {
        exitKiosk(a)
        if (isDeviceOwner(a)) {
            @Suppress("DEPRECATION") dpm(a).clearDeviceOwnerApp(a.packageName)
        }
    }

    fun inLockTask(ctx: Context): Boolean =
        ctx.getSystemService(ActivityManager::class.java).lockTaskModeState != ActivityManager.LOCK_TASK_MODE_NONE
}
