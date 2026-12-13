package dev.myleshen.fokus

import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.IBinder
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Keeps the session process alive so it can end on time while the phone is awake.
 * The AlarmManager alarm remains the backstop when the process is killed or asleep.
 */
class FocusService : Service() {

    companion object {
        private const val EXTRA_ENDS_AT = "ends_at"
        private const val EXTRA_PAUSED = "paused"
        private const val EXTRA_REMAINING = "remaining_ms"

        fun start(context: Context, endsAt: Long) {
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, FocusService::class.java)
                        .putExtra(EXTRA_ENDS_AT, endsAt)
                        .putExtra(EXTRA_PAUSED, false),
                )
            }
        }

        fun startPaused(context: Context, remainingMs: Long) {
            runCatching {
                ContextCompat.startForegroundService(
                    context,
                    Intent(context, FocusService::class.java)
                        .putExtra(EXTRA_PAUSED, true)
                        .putExtra(EXTRA_REMAINING, remainingMs),
                )
            }
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, FocusService::class.java))
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private var timer: Job? = null
    private var widgetTicker: Job? = null

    private val userPresent = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            scope.launch { FocusController.get(context).onAlarm() }
        }
    }

    override fun onCreate() {
        super.onCreate()
        registerReceiver(userPresent, IntentFilter(Intent.ACTION_USER_PRESENT))
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val paused = intent?.getBooleanExtra(EXTRA_PAUSED, false) ?: false
        if (paused) {
            val remaining = intent?.getLongExtra(EXTRA_REMAINING, 0L) ?: 0L
            if (remaining <= 0L) {
                stopSelf()
                return START_NOT_STICKY
            }
            startForeground(
                FocusNotification.NOTIFICATION_ID,
                FocusNotification.build(this, 0L, paused = true, remainingMs = remaining),
            )
            timer?.cancel()
            timer = null
            widgetTicker?.cancel()
            widgetTicker = null
            return START_NOT_STICKY
        }

        val endsAt = intent?.getLongExtra(EXTRA_ENDS_AT, 0L) ?: 0L
        if (endsAt <= 0L) {
            stopSelf()
            return START_NOT_STICKY
        }

        startForeground(FocusNotification.NOTIFICATION_ID, FocusNotification.build(this, endsAt))
        timer?.cancel()
        timer = scope.launch {
            val remaining = endsAt - System.currentTimeMillis()
            if (remaining > 0) delay(remaining)
            FocusController.get(this@FocusService).onAlarm()
            stopSelf()
        }
        widgetTicker?.cancel()
        widgetTicker = scope.launch {
            while (isActive) {
                delay(30_000)
                FocusWidgetProvider.refreshAll(
                    this@FocusService,
                    SessionStore(this@FocusService).session.first(),
                )
            }
        }
        return START_NOT_STICKY
    }

    override fun onDestroy() {
        unregisterReceiver(userPresent)
        timer?.cancel()
        widgetTicker?.cancel()
        scope.cancel()
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
