package dev.myleshen.fokus

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.SystemClock
import android.view.View
import android.widget.RemoteViews
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

private const val ACTION_TOGGLE = "dev.myleshen.fokus.widget.TOGGLE"
private const val ACTION_START = "dev.myleshen.fokus.widget.START"
private const val ACTION_END = "dev.myleshen.fokus.widget.END"
private const val ACTION_PAUSE = "dev.myleshen.fokus.widget.PAUSE"
private const val ACTION_RESUME = "dev.myleshen.fokus.widget.RESUME"
private const val ACTION_EXTEND = "dev.myleshen.fokus.widget.EXTEND"
private const val EXTRA_MINUTES = "minutes"

private const val DEFAULT_START_MINUTES = 60
private const val EXTEND_MINUTES = 15

private val WIDGET_ACTIONS = setOf(
    ACTION_TOGGLE,
    ACTION_START,
    ACTION_END,
    ACTION_PAUSE,
    ACTION_RESUME,
    ACTION_EXTEND,
)

private const val REQUEST_TOGGLE = 10
private const val REQUEST_END = 2
private const val REQUEST_PAUSE = 3
private const val REQUEST_RESUME = 4
private const val REQUEST_EXTEND = 5
private const val REQUEST_START_BASE = 100

private val COLOR_ACCENT = 0xFFB8C4FF.toInt()
private val COLOR_TEXT = 0xFFE6E9EF.toInt()
private val COLOR_MUTED = 0xFFC3CAD6.toInt()

/**
 * Shared behaviour for the three home screen widgets. Each concrete provider owns one
 * layout; every action refreshes all widgets because they all show the same session.
 */
abstract class FocusWidgetProvider : AppWidgetProvider() {

    companion object {
        fun refreshAll(context: Context, session: FocusSession?) {
            val manager = AppWidgetManager.getInstance(context)
            for (provider in listOf(FocusWidget1x1(), FocusWidget4x1(), FocusWidget2x2())) {
                val component = ComponentName(context, provider.javaClass)
                if (manager.getAppWidgetIds(component).isNotEmpty()) {
                    manager.updateAppWidget(component, provider.render(context, session))
                }
            }
        }
    }

    abstract fun render(context: Context, session: FocusSession?): RemoteViews

    override fun onUpdate(
        context: Context,
        appWidgetManager: AppWidgetManager,
        appWidgetIds: IntArray,
    ) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                refreshAll(context, SessionStore(context).session.first())
            } finally {
                pending.finish()
            }
        }
    }

    private suspend fun startOrOpen(
        context: Context,
        controller: FocusController,
        minutes: Int,
    ) {
        if (!controller.hasDndAccess()) {
            openApp(context)
            return
        }
        controller.start(minutes).onFailure { openApp(context) }
    }

    private fun openApp(context: Context) {
        context.startActivity(
            Intent(context, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
        )
    }

    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action == null || action !in WIDGET_ACTIONS) {
            super.onReceive(context, intent)
            return
        }
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val controller = FocusController.get(context)
                runCatching {
                    when (action) {
                        ACTION_TOGGLE ->
                            if (controller.session.first() == null) {
                                startOrOpen(context, controller, DEFAULT_START_MINUTES)
                            } else {
                                controller.stop()
                            }

                        ACTION_START -> startOrOpen(
                            context,
                            controller,
                            intent.getIntExtra(EXTRA_MINUTES, DEFAULT_START_MINUTES),
                        )

                        ACTION_END -> controller.stop()
                        ACTION_PAUSE -> controller.pause()
                        ACTION_RESUME -> controller.resume()
                        ACTION_EXTEND -> controller.extend(EXTEND_MINUTES)
                    }
                }
                refreshAll(context, controller.session.first())
            } finally {
                pending.finish()
            }
        }
    }
}

class FocusWidget1x1 : FocusWidgetProvider() {
    override fun render(context: Context, session: FocusSession?) =
        views1x1(context, session, javaClass)
}

class FocusWidget4x1 : FocusWidgetProvider() {
    override fun render(context: Context, session: FocusSession?) =
        views4x1(context, session, javaClass)
}

class FocusWidget2x2 : FocusWidgetProvider() {
    override fun render(context: Context, session: FocusSession?) =
        views2x2(context, session, javaClass)
}

private fun views1x1(
    context: Context,
    session: FocusSession?,
    target: Class<*>,
): RemoteViews {
    val views = RemoteViews(context.packageName, R.layout.widget_1x1)
    when {
        session == null -> {
            views.setViewVisibility(R.id.widget_ring, View.GONE)
            views.setTextViewText(R.id.widget_title, "Fokus")
            views.setTextViewText(R.id.widget_state, "Start")
            views.setTextColor(R.id.widget_state, COLOR_ACCENT)
        }

        session.paused -> {
            views.setViewVisibility(R.id.widget_ring, View.VISIBLE)
            bindRing(views, context, session, 96)
            views.setTextViewText(R.id.widget_title, "Paused")
            views.setTextViewText(R.id.widget_state, shortRemaining(session.remainingMs))
            views.setTextColor(R.id.widget_state, COLOR_MUTED)
        }

        else -> {
            views.setViewVisibility(R.id.widget_ring, View.VISIBLE)
            bindRing(views, context, session, 96)
            val remaining = session.endsAt - System.currentTimeMillis()
            views.setTextViewText(R.id.widget_title, "Focus")
            views.setTextViewText(R.id.widget_state, shortRemaining(remaining))
            views.setTextColor(R.id.widget_state, COLOR_TEXT)
        }
    }
    views.setOnClickPendingIntent(
        R.id.widget_root,
        actionIntent(context, target, ACTION_TOGGLE, REQUEST_TOGGLE),
    )
    views.setContentDescription(
        R.id.widget_root,
        when {
            session == null -> "Start 60 minute focus session"
            session.paused -> "Focus paused. Stop session"
            else -> "Focus active. Stop session"
        },
    )
    return views
}

private fun views4x1(
    context: Context,
    session: FocusSession?,
    target: Class<*>,
): RemoteViews {
    val views = RemoteViews(context.packageName, R.layout.widget_4x1)
    if (session == null) {
        views.setViewVisibility(R.id.widget_idle, View.VISIBLE)
        views.setViewVisibility(R.id.widget_active, View.GONE)
        views.setOnClickPendingIntent(
            R.id.widget_chip_15,
            startIntent(context, target, 15),
        )
        views.setOnClickPendingIntent(
            R.id.widget_chip_30,
            startIntent(context, target, 30),
        )
        views.setOnClickPendingIntent(
            R.id.widget_chip_60,
            startIntent(context, target, 60),
        )
        views.setOnClickPendingIntent(
            R.id.widget_chip_90,
            startIntent(context, target, 90),
        )
    } else {
        views.setViewVisibility(R.id.widget_idle, View.GONE)
        views.setViewVisibility(R.id.widget_active, View.VISIBLE)
        bindRing(views, context, session, 76)
        bindCountdown(views, session, R.id.widget_chrono, R.id.widget_remaining)
        bindPause(views, context, target, session.paused)
        views.setOnClickPendingIntent(
            R.id.widget_end,
            actionIntent(context, target, ACTION_END, REQUEST_END),
        )
        views.setOnClickPendingIntent(
            R.id.widget_extend,
            actionIntent(context, target, ACTION_EXTEND, REQUEST_EXTEND),
        )
    }
    return views
}

private fun views2x2(
    context: Context,
    session: FocusSession?,
    target: Class<*>,
): RemoteViews {
    val views = RemoteViews(context.packageName, R.layout.widget_2x2)
    if (session == null) {
        views.setViewVisibility(R.id.widget_idle, View.VISIBLE)
        views.setViewVisibility(R.id.widget_active, View.GONE)
        views.setOnClickPendingIntent(
            R.id.widget_start,
            startIntent(context, target, DEFAULT_START_MINUTES),
        )
    } else {
        views.setViewVisibility(R.id.widget_idle, View.GONE)
        views.setViewVisibility(R.id.widget_active, View.VISIBLE)
        views.setTextViewText(R.id.widget_title, if (session.paused) "Paused" else "Focus")
        bindRing(views, context, session, 96)
        bindCountdown(views, session, R.id.widget_chrono, R.id.widget_remaining)
        bindPause(views, context, target, session.paused)
        views.setOnClickPendingIntent(
            R.id.widget_end,
            actionIntent(context, target, ACTION_END, REQUEST_END),
        )
        views.setOnClickPendingIntent(
            R.id.widget_extend,
            actionIntent(context, target, ACTION_EXTEND, REQUEST_EXTEND),
        )
    }
    return views
}

private fun bindRing(
    views: RemoteViews,
    context: Context,
    session: FocusSession,
    sizeDp: Int,
) {
    val total = session.totalMs.takeIf { it > 0 } ?: (session.durationMinutes * 60_000L)
    val remaining = if (session.paused) {
        session.remainingMs
    } else {
        (session.endsAt - System.currentTimeMillis()).coerceAtLeast(0L)
    }
    val progress = if (total > 0L) remaining.toFloat() / total else 1f
    views.setImageViewBitmap(R.id.widget_ring, WidgetRing.bitmap(context, progress, sizeDp))
}

// A running session uses a chronometer so the launcher ticks it without our process.
// A paused session has no end time, so it shows the frozen remaining text instead.
private fun bindCountdown(
    views: RemoteViews,
    session: FocusSession,
    chronoId: Int,
    textId: Int,
) {
    if (session.paused) {
        views.setViewVisibility(chronoId, View.GONE)
        views.setViewVisibility(textId, View.VISIBLE)
        views.setTextViewText(textId, formatRemaining(session.remainingMs))
    } else {
        val base = SystemClock.elapsedRealtime() + (session.endsAt - System.currentTimeMillis())
        views.setViewVisibility(chronoId, View.VISIBLE)
        views.setViewVisibility(textId, View.GONE)
        views.setChronometer(chronoId, base, null, true)
        views.setChronometerCountDown(chronoId, true)
    }
}

private fun bindPause(
    views: RemoteViews,
    context: Context,
    target: Class<*>,
    paused: Boolean,
) {
    views.setTextViewText(R.id.widget_pause, if (paused) "Resume" else "Pause")
    views.setOnClickPendingIntent(
        R.id.widget_pause,
        if (paused) {
            actionIntent(context, target, ACTION_RESUME, REQUEST_RESUME)
        } else {
            actionIntent(context, target, ACTION_PAUSE, REQUEST_PAUSE)
        },
    )
}

private fun actionIntent(
    context: Context,
    target: Class<*>,
    action: String,
    requestCode: Int,
    minutes: Int? = null,
): PendingIntent {
    val intent = Intent(context, target).setAction(action)
    if (minutes != null) intent.putExtra(EXTRA_MINUTES, minutes)
    return PendingIntent.getBroadcast(
        context,
        requestCode,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}

private fun startIntent(
    context: Context,
    target: Class<*>,
    minutes: Int,
): PendingIntent =
    actionIntent(context, target, ACTION_START, REQUEST_START_BASE + minutes, minutes)

private fun shortRemaining(millis: Long): String {
    val totalMinutes = (millis.coerceAtLeast(0) + 59_999) / 60_000
    val hours = totalMinutes / 60
    return if (hours > 0) "${hours}h ${totalMinutes % 60}m" else "${totalMinutes}m"
}

private fun formatRemaining(millis: Long): String {
    val totalSeconds = millis.coerceAtLeast(0) / 1_000
    val hours = totalSeconds / 3_600
    return if (hours > 0) {
        "%d:%02d:%02d".format(hours, (totalSeconds % 3_600) / 60, totalSeconds % 60)
    } else {
        "%02d:%02d".format(totalSeconds / 60, totalSeconds % 60)
    }
}
