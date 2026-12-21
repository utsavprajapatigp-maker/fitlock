package com.fitlock.app.lock

import android.content.Context
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager

/**
 * A 1x1 pixel, invisible, untouchable overlay window.
 *
 * Since Android 15, an app with "Display over other apps" may only bring an
 * activity to the front from the background while one of its overlay windows
 * is on screen. Keeping this tiny window up while apps are locked lets the
 * lock screen appear. It is removed when apps are unlocked or the screen is off.
 * It draws nothing, takes no touches and uses no measurable battery.
 */
class OverlayAnchor(private val context: Context) {

    private val main = Handler(Looper.getMainLooper())
    private val wm = context.getSystemService(WindowManager::class.java)
    private var view: View? = null

    fun show() = main.post {
        if (view != null || !Settings.canDrawOverlays(context)) return@post
        val params = WindowManager.LayoutParams(
            1, 1,
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            title = "FitLock"
        }
        val v = View(context)
        runCatching { wm.addView(v, params) }.onSuccess { view = v }
    }

    fun hide() = main.post {
        view?.let { runCatching { wm.removeView(it) } }
        view = null
    }
}
