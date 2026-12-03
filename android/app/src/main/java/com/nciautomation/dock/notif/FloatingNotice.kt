package com.nciautomation.dock.notif

import android.content.Context
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.widget.LinearLayout
import android.widget.TextView

/**
 * Aviso flotante breve sobre cualquier app («Sesión finalizada» y el nombre). Usa el permiso «Mostrar sobre otras apps»,
 * no recibe toques y se retira solo a los [SHOW_MS] ms. Solo muestra texto ya visible en el dock (nombre del proyecto).
 */
object FloatingNotice {
    const val SHOW_MS = 3000L
    private val main = Handler(Looper.getMainLooper())
    private var current: View? = null
    private var remove: Runnable? = null

    fun show(ctx: Context, title: String, name: String) {
        if (!android.provider.Settings.canDrawOverlays(ctx)) return
        main.post {
            val app = ctx.applicationContext
            val wm = app.getSystemService(WindowManager::class.java) ?: return@post
            dismiss(wm)
            val d = app.resources.displayMetrics.density
            val box = LinearLayout(app).apply {
                orientation = LinearLayout.VERTICAL
                setPadding((22 * d).toInt(), (12 * d).toInt(), (22 * d).toInt(), (12 * d).toInt())
                background = GradientDrawable().apply {
                    setColor(Color.parseColor("#F2101420")); cornerRadius = 22 * d
                    setStroke((1.5f * d).toInt(), Color.parseColor("#FF3DDC97"))
                }
                elevation = 12 * d
                alpha = 0f
            }
            box.addView(TextView(app).apply { text = title; setTextColor(Color.parseColor("#FF3DDC97")); textSize = 13f; typeface = Typeface.DEFAULT_BOLD })
            box.addView(TextView(app).apply { text = name; setTextColor(Color.WHITE); textSize = 17f; typeface = Typeface.DEFAULT_BOLD; maxLines = 1; maxWidth = (360 * d).toInt(); ellipsize = android.text.TextUtils.TruncateAt.END })
            val lp = WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT,
            ).apply { gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL; y = (36 * d).toInt() }
            try { wm.addView(box, lp) } catch (_: Exception) { return@post }
            current = box
            box.animate().alpha(1f).setDuration(180).start()
            val r = Runnable { dismiss(wm) }
            remove = r
            main.postDelayed(r, SHOW_MS)
        }
    }

    private fun dismiss(wm: WindowManager) {
        remove?.let { main.removeCallbacks(it) }; remove = null
        current?.let { try { wm.removeView(it) } catch (_: Exception) {} }
        current = null
    }
}
