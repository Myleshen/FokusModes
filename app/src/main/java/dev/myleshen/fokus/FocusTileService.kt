package dev.myleshen.fokus

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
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
 * Quick Settings tile: opens the duration picker when idle, or the app when active.
 */
class FocusTileService : TileService() {

    companion object {
        private const val TICK_MS = 30_000L

        /** Called by [FocusController] after any session change to refresh the tile. */
        fun requestUpdate(context: Context) {
            TileService.requestListeningState(
                context,
                ComponentName(context, FocusTileService::class.java),
            )
        }
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var listening: Job? = null

    // Only touched from the main-thread scope.
    private var session: FocusSession? = null

    override fun onStartListening() {
        super.onStartListening()
        listening?.cancel()
        listening = scope.launch {
            launch {
                while (isActive) {
                    delay(TICK_MS)
                    session?.let { render(it) }
                }
            }
            FocusController.get(this@FocusTileService).session.collect {
                session = it
                render(it)
            }
        }
    }

    override fun onStopListening() {
        listening?.cancel()
        listening = null
        super.onStopListening()
    }

    override fun onClick() {
        val controller = FocusController.get(this)
        scope.launch {
            if (controller.session.first() != null) {
                openApp()
                return@launch
            }
            // Without DND access start() always fails, so open the app's permission card.
            if (!controller.hasDndAccess()) {
                openApp()
                return@launch
            }
            openDurationPicker()
        }
    }

    override fun onDestroy() {
        listening?.cancel()
        scope.cancel()
        super.onDestroy()
    }

    private fun render(active: FocusSession?) {
        val tile = qsTile ?: return
        tile.state = if (active == null) Tile.STATE_INACTIVE else Tile.STATE_ACTIVE
        tile.label = "Fokus"
        tile.subtitle = when {
            active == null -> "Tap to choose duration"
            active.paused -> "Paused"
            else -> "${formatRemaining(active.endsAt - System.currentTimeMillis())} left"
        }
        tile.updateTile()
    }

    private fun formatRemaining(millis: Long): String {
        val totalMinutes = (millis.coerceAtLeast(0) + 59_999) / 60_000
        val hours = totalMinutes / 60
        return if (hours > 0) "%dh %02dm".format(hours, totalMinutes % 60) else "${totalMinutes}m"
    }

    private fun openApp() =
        openActivity(Intent(this, MainActivity::class.java))

    private fun openDurationPicker() =
        openActivity(Intent(this, DurationPickerActivity::class.java))

    @SuppressLint("StartActivityAndCollapseDeprecated")
    private fun openActivity(intent: Intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startActivityAndCollapse(
                PendingIntent.getActivity(
                    this,
                    intent.component?.className?.hashCode() ?: 0,
                    intent,
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
                ),
            )
        } else {
            @Suppress("DEPRECATION")
            startActivityAndCollapse(intent)
        }
    }
}
