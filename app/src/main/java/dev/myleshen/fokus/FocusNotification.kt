package dev.myleshen.fokus

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Icon
import android.os.Build
import android.text.format.DateFormat
import androidx.core.content.ContextCompat
import java.util.Date

object FocusNotification {

    private const val CHANNEL_ID = "focus_session"
    const val NOTIFICATION_ID = 42

    @SuppressLint("MissingPermission")
    fun show(context: Context, session: FocusSession) {
        val manager = context.getSystemService(NotificationManager::class.java)
        if (!manager.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            return
        }
        manager.notify(
            NOTIFICATION_ID,
            build(context, session.endsAt, session.paused, session.remainingMs),
        )
    }

    fun build(
        context: Context,
        endsAt: Long,
        paused: Boolean = false,
        remainingMs: Long = 0L,
    ): Notification {
        val manager = context.getSystemService(NotificationManager::class.java)
        val channel = NotificationChannel(
            CHANNEL_ID,
            "Focus session",
            NotificationManager.IMPORTANCE_DEFAULT,
        ).apply {
            description = "Shows the active focus session"
            setShowBadge(false)
            setSound(null, null)
            enableVibration(false)
            if (manager.isNotificationPolicyAccessGranted) {
                setBypassDnd(true)
            }
        }
        manager.createNotificationChannel(channel)

        val endAction = Notification.Action.Builder(
            Icon.createWithResource(context, android.R.drawable.ic_menu_close_clear_cancel),
            "End",
            actionIntent(context, FocusController.ACTION_END, 2),
        ).build()
        val pauseAction = Notification.Action.Builder(
            Icon.createWithResource(context, android.R.drawable.ic_media_pause),
            if (paused) "Resume" else "Pause",
            actionIntent(
                context,
                if (paused) FocusController.ACTION_RESUME else FocusController.ACTION_PAUSE,
                3,
            ),
        ).build()
        val extendAction = Notification.Action.Builder(
            Icon.createWithResource(context, android.R.drawable.ic_menu_add),
            "+15 min",
            actionIntent(context, FocusController.ACTION_EXTEND, 5),
        ).build()

        return Notification.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle(if (paused) "Focus paused" else "Focus active")
            .setContentText(
                if (paused) {
                    "${formatRemaining(remainingMs)} left · DND still on"
                } else {
                    "Ends at ${DateFormat.getTimeFormat(context).format(Date(endsAt))}"
                },
            )
            .setWhen(endsAt)
            .setShowWhen(!paused)
            .setUsesChronometer(!paused)
            .setChronometerCountDown(!paused)
            .setOngoing(true)
            .setAutoCancel(false)
            .setOnlyAlertOnce(true)
            .setVisibility(Notification.VISIBILITY_PUBLIC)
            .setCategory(Notification.CATEGORY_STATUS)
            .setContentIntent(contentIntent(context))
            .addAction(endAction)
            .addAction(pauseAction)
            .addAction(extendAction)
            .build()
    }

    private fun formatRemaining(millis: Long): String {
        val totalMinutes = (millis.coerceAtLeast(0) + 59_999) / 60_000
        val hours = totalMinutes / 60
        val minutes = totalMinutes % 60
        return if (hours > 0) "${hours}h ${minutes}m" else "${minutes}m"
    }

    fun cancel(context: Context) {
        context.getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)
    }

    private fun contentIntent(context: Context): PendingIntent = PendingIntent.getActivity(
        context,
        0,
        Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun actionIntent(context: Context, action: String, requestCode: Int): PendingIntent =
        PendingIntent.getBroadcast(
            context,
            requestCode,
            Intent(context, FocusActionReceiver::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
}
