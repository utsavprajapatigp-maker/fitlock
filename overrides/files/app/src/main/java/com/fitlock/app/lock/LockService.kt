package com.fitlock.app.lock

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.os.PowerManager
import android.os.SystemClock
import android.provider.Settings
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.fitlock.app.Config
import com.fitlock.app.FitLockApp
import com.fitlock.app.R
import com.fitlock.app.data.LockState
import com.fitlock.app.data.Prefs
import com.fitlock.app.ui.LockActivity
import com.fitlock.app.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * The lock engine.
 *
 * Battery design:
 *  - Screen OFF  → the check loop is fully stopped (0 CPU). Woken only by SCREEN_ON.
 *  - Unlocked    → no checks at all; the loop sleeps until the earned time runs out.
 *  - Locked + screen ON → one tiny usage-events query every 800 ms.
 *  - No wakelocks, no alarms, no network, no location, no GPS.
 */
class LockService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var monitorJob: Job? = null

    @Volatile private var state: LockState? = null
    private lateinit var detector: ForegroundAppDetector
    private lateinit var allowList: AllowList
    private val anchor by lazy { OverlayAnchor(this) }

    private var currentPkg: String? = null
    private var lastLockLaunch = 0L
    private var lastNotificationText = ""

    private val screenReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> stopMonitor()
                Intent.ACTION_SCREEN_ON, Intent.ACTION_USER_PRESENT -> startMonitor()
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        detector = ForegroundAppDetector(this)
        allowList = AllowList(this)

        val notification = buildNotification(getString(R.string.notif_locked))
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            if (Build.VERSION.SDK_INT >= 34) ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE else 0
        )

        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
            addAction(Intent.ACTION_USER_PRESENT)
        }
        ContextCompat.registerReceiver(this, screenReceiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)

        scope.launch {
            Prefs.state(this@LockService).collect { s ->
                state = s
                if (!s.lockEnabled) stopSelf()
            }
        }

        if (getSystemService(PowerManager::class.java).isInteractive) startMonitor()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_STICKY

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onDestroy() {
        anchor.hide()
        runCatching { unregisterReceiver(screenReceiver) }
        scope.cancel()
        super.onDestroy()
    }

    @Synchronized
    private fun startMonitor() {
        if (monitorJob?.isActive == true) return
        allowList.refresh()
        detector.reset()
        currentPkg = null
        monitorJob = scope.launch { monitorLoop() }
    }

    @Synchronized
    private fun stopMonitor() {
        monitorJob?.cancel()
        monitorJob = null
        anchor.hide()
    }

    private suspend fun monitorLoop() {
        while (currentCoroutineContext().isActive) {
            val s = state
            if (s == null) {
                delay(300)
                continue
            }

            val remaining = s.remainingMs(this)
            if (remaining > 0) {
                anchor.hide()
                val minutes = ((remaining + 59_999) / 60_000).toInt()
                updateNotification(getString(R.string.notif_unlocked, minutes))
                // Sleep until the next minute tick or the end of the unlock. No polling.
                delay(minOf(remaining, 60_000L) + 50)
                continue
            }

            if (!Settings.canDrawOverlays(this)) {
                anchor.hide()
                updateNotification(getString(R.string.notif_missing_permission))
                delay(5_000)
                continue
            }

            updateNotification(getString(R.string.notif_locked))
            // Android 15+: a background app may open the lock screen only while it shows an overlay.
            anchor.show()
            detector.poll()?.let { currentPkg = it }
            val pkg = currentPkg
            if (pkg != null && !allowList.isAllowed(pkg, s.extraAllowed)) {
                launchLock(pkg)
            }
            delay(Config.POLL_INTERVAL_MS)
        }
    }

    private fun launchLock(pkg: String) {
        val now = SystemClock.elapsedRealtime()
        if (now - lastLockLaunch < 1_500) return
        lastLockLaunch = now
        val intent = Intent(this, LockActivity::class.java)
            .putExtra(LockActivity.EXTRA_PACKAGE, pkg)
            .addFlags(
                Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP or
                    Intent.FLAG_ACTIVITY_NO_ANIMATION
            )
        runCatching { startActivity(intent) }
    }

    private fun updateNotification(text: String) {
        if (text == lastNotificationText) return
        lastNotificationText = text
        runCatching {
            NotificationManagerCompat.from(this).notify(NOTIFICATION_ID, buildNotification(text))
        }
    }

    private fun buildNotification(text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        return NotificationCompat.Builder(this, FitLockApp.CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_notification)
            .setContentTitle(getString(R.string.app_name))
            .setContentText(text)
            .setContentIntent(open)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setSilent(true)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .build()
    }

    companion object {
        private const val NOTIFICATION_ID = 42

        fun start(context: Context) {
            ContextCompat.startForegroundService(context, Intent(context, LockService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, LockService::class.java))
        }
    }
}
