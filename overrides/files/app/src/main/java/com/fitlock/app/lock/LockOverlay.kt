package com.fitlock.app.lock

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.KeyEvent
import android.view.View
import android.view.WindowManager
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import com.fitlock.app.workout.WorkoutActivity

/**
 * The lock screen, drawn as a full-screen "Display over other apps" window on top of
 * the blocked app. Unlike opening an activity from the background, Android never blocks
 * this, on any version or brand. It covers the app completely and takes all touches.
 */
class LockOverlay(
    private val context: Context,
    /** Called when the user leaves the lock screen with one of its buttons. */
    private val onDismissed: () -> Unit = {},
) {

    private val main = Handler(Looper.getMainLooper())
    private val wm = context.getSystemService(WindowManager::class.java)
    private var root: View? = null
    private var titleView: TextView? = null

    fun show(pkg: String) = main.post {
        if (root == null) {
            if (!Settings.canDrawOverlays(context)) return@post
            val view = build()
            val added = runCatching { wm.addView(view, params()) }.isSuccess
            if (!added) return@post
            root = view
        }
        titleView?.text = "${labelFor(pkg)} is locked"
    }

    fun hide() = main.post {
        root?.let { runCatching { wm.removeView(it) } }
        root = null
        titleView = null
    }

    private fun params() = WindowManager.LayoutParams(
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.MATCH_PARENT,
        WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY,
        WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
        PixelFormat.OPAQUE
    ).apply {
        gravity = Gravity.TOP or Gravity.START
        title = "FitLock lock screen"
    }

    private fun open(intent: Intent) {
        runCatching { context.startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
        onDismissed()
    }

    private fun goHome() {
        open(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
        hide()
    }

    private fun build(): View {
        val density = context.resources.displayMetrics.density
        fun dp(v: Int) = (v * density).toInt()
        val accent = 0xFF7CDA8C.toInt()

        fun button(text: String, filled: Boolean, onClick: () -> Unit) = Button(context).apply {
            this.text = text
            isAllCaps = false
            textSize = 16f
            setTextColor(if (filled) Color.BLACK else Color.WHITE)
            background = GradientDrawable().apply {
                cornerRadius = dp(26).toFloat()
                if (filled) setColor(accent) else {
                    setColor(Color.TRANSPARENT)
                    setStroke(dp(1), accent)
                }
            }
            setOnClickListener { onClick() }
        }

        fun lp(top: Int) = LinearLayout.LayoutParams(
            LinearLayout.LayoutParams.MATCH_PARENT, dp(52)
        ).apply { topMargin = dp(top) }

        val column = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER
            setPadding(dp(28), dp(48), dp(28), dp(48))
        }
        column.addView(TextView(context).apply {
            text = "🔒"
            textSize = 56f
            gravity = Gravity.CENTER
        })
        val t = TextView(context).apply {
            textSize = 24f
            setTextColor(Color.WHITE)
            typeface = Typeface.DEFAULT_BOLD
            gravity = Gravity.CENTER
            setPadding(0, dp(20), 0, dp(8))
        }
        titleView = t
        column.addView(t)
        column.addView(TextView(context).apply {
            text = "Finish a quick workout to unlock your apps: squats, push-ups, " +
                "jumping jacks, plank, yoga or a walk."
            textSize = 16f
            setTextColor(0xFFB0BEC5.toInt())
            gravity = Gravity.CENTER
        })
        column.addView(button("Choose a workout", true) {
            open(Intent(context, WorkoutActivity::class.java))
            hide()
        }, lp(32))
        column.addView(button("Phone", false) {
            open(Intent(Intent.ACTION_DIAL))
            hide()
        }, lp(16))
        column.addView(button("Messages", false) {
            open(Intent.makeMainSelectorActivity(Intent.ACTION_MAIN, Intent.CATEGORY_APP_MESSAGING))
            hide()
        }, lp(12))
        column.addView(button("Go to home screen", false) { goHome() }, lp(12))

        // Back button on the lock screen goes home instead of reaching the locked app.
        val frame = object : FrameLayout(context) {
            override fun dispatchKeyEvent(event: KeyEvent): Boolean {
                if (event.keyCode == KeyEvent.KEYCODE_BACK) {
                    if (event.action == KeyEvent.ACTION_UP) goHome()
                    return true
                }
                return super.dispatchKeyEvent(event)
            }
        }
        frame.setBackgroundColor(0xFF101418.toInt())
        frame.isClickable = true // swallow every touch so the app underneath can't be used
        frame.addView(
            column,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.MATCH_PARENT
            )
        )
        return frame
    }

    @Suppress("DEPRECATION")
    private fun labelFor(pkg: String): String = runCatching {
        val pm = context.packageManager
        pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0)).toString()
    }.getOrDefault("This app")
}
