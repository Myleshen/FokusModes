package dev.myleshen.fokus

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.drawable.Icon
import android.media.AudioAttributes
import android.media.MediaPlayer
import android.media.RingtoneManager
import android.net.Uri
import android.os.IBinder
import android.os.PowerManager
import android.util.Log
import android.webkit.MimeTypeMap
import androidx.core.content.ContextCompat
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

data class EndSoundSettings(
    val enabled: Boolean = true,
    val volumePercent: Int = 50,
    val customPath: String? = null,
)

object EndSound {
    const val ACTION_STOP = "dev.myleshen.fokus.STOP_SOUND"
    const val EXTRA_PREVIEW = "preview"
    private const val ACTION_PLAY = "dev.myleshen.fokus.PLAY_SOUND"
    private const val TAG = "FokusEndSound"

    fun play(context: Context) = start(context, preview = false)

    fun preview(context: Context) = start(context, preview = true)

    fun stop(context: Context) {
        context.stopService(Intent(context, EndSoundService::class.java))
    }

    private fun start(context: Context, preview: Boolean) {
        Log.i(TAG, "Starting the end sound service (preview=$preview)")
        runCatching {
            ContextCompat.startForegroundService(
                context,
                Intent(context, EndSoundService::class.java)
                    .setAction(ACTION_PLAY)
                    .putExtra(EXTRA_PREVIEW, preview),
            )
        }.onFailure { Log.w(TAG, "Could not start the end sound", it) }
    }

    /** Copies the picked file into app storage so playback never depends on a picker grant. */
    suspend fun setCustomSound(context: Context, uri: Uri): Result<Unit> =
        withContext(Dispatchers.IO) {
            runCatching {
                val extension = MimeTypeMap.getSingleton()
                    .getExtensionFromMimeType(context.contentResolver.getType(uri))
                val target = File(
                    context.filesDir,
                    if (extension == null) "end_sound" else "end_sound.$extension",
                )
                val input = context.contentResolver.openInputStream(uri)
                    ?: error("Could not read that file")
                input.use { source -> target.outputStream().use { source.copyTo(it) } }
                val store = SessionStore(context)
                store.loadEndSound().customPath
                    ?.let { previous -> File(previous).takeIf { it != target }?.delete() }
                store.saveEndSoundPath(target.absolutePath)
            }
        }

    suspend fun clearCustomSound(context: Context) = withContext(Dispatchers.IO) {
        val store = SessionStore(context)
        store.loadEndSound().customPath?.let { path -> runCatching { File(path).delete() } }
        store.saveEndSoundPath(null)
    }
}

/**
 * Plays the end sound in its own foreground service so playback survives the alarm
 * receiver returning and the session process being killed.
 */
class EndSoundService : Service() {

    companion object {
        private const val CHANNEL_ID = "end_sound"
        private const val NOTIFICATION_ID = 43
        private const val FADE_MS = 5_000L
        private const val STEP_MS = 50L
        private const val TAG = "FokusEndSound"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var player: MediaPlayer? = null
    private var playJob: Job? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (intent?.action == EndSound.ACTION_STOP) {
            stopSelf()
            return START_NOT_STICKY
        }
        startForeground(
            NOTIFICATION_ID,
            notification(),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PLAYBACK,
        )
        val preview = intent?.getBooleanExtra(EndSound.EXTRA_PREVIEW, false) == true
        playJob?.cancel()
        playJob = scope.launch { play(preview) }
        return START_NOT_STICKY
    }

    private suspend fun play(preview: Boolean) {
        val settings = SessionStore(this).loadEndSound()
        if (!settings.enabled && !preview) {
            stopSelf()
            return
        }

        player?.release()
        player = null

        val custom = settings.customPath?.let(::File)?.takeIf { it.canRead() }
        if (settings.customPath != null && custom == null) {
            Log.w(TAG, "Custom sound is missing, using the system alarm sound")
        }
        val source = if (custom != null) {
            Uri.fromFile(custom)
        } else {
            RingtoneManager.getActualDefaultRingtoneUri(this, RingtoneManager.TYPE_ALARM)
                ?: RingtoneManager.getValidRingtoneUri(this)
        }
        if (source == null) {
            Log.w(TAG, "No alarm sound is configured")
            stopSelf()
            return
        }
        val mediaPlayer = try {
            MediaPlayer().apply {
                setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build(),
                )
                setWakeMode(applicationContext, PowerManager.PARTIAL_WAKE_LOCK)
                setDataSource(this@EndSoundService, source)
                prepare()
                setVolume(0f, 0f)
                setOnCompletionListener { stopSelf() }
            }
        } catch (error: Exception) {
            Log.w(TAG, "Could not play $source", error)
            stopSelf()
            return
        }

        player = mediaPlayer
        mediaPlayer.start()

        val cap = settings.volumePercent.coerceIn(1, 100) / 100f
        // Never fade through the whole clip: short alarm tones would never reach the cap.
        val fadeMs = minOf(FADE_MS, mediaPlayer.duration.toLong() / 2).coerceAtLeast(STEP_MS)
        val steps = (fadeMs / STEP_MS).toInt().coerceAtLeast(1)
        Log.i(TAG, "Playing the end sound at ${settings.volumePercent}% for $fadeMs ms fade")
        for (step in 1..steps) {
            delay(STEP_MS)
            val gain = cap * step / steps
            mediaPlayer.setVolume(gain, gain)
        }
        mediaPlayer.setVolume(cap, cap)
    }

    private fun notification(): Notification {
        val manager = getSystemService(NotificationManager::class.java)
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "End sound", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Plays briefly when a focus session ends"
                setSound(null, null)
                enableVibration(false)
                setShowBadge(false)
            },
        )
        val stop = PendingIntent.getService(
            this,
            0,
            Intent(this, EndSoundService::class.java).setAction(EndSound.ACTION_STOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        val stopAction = Notification.Action.Builder(
            Icon.createWithResource(this, android.R.drawable.ic_media_pause),
            "Stop",
            stop,
        ).build()
        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_lock_idle_alarm)
            .setContentTitle("Session finished")
            .setContentText("Playing the end sound")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(Notification.CATEGORY_SERVICE)
            .addAction(stopAction)
            .build()
    }

    override fun onDestroy() {
        playJob?.cancel()
        scope.cancel()
        player?.release()
        player = null
        stopForeground(STOP_FOREGROUND_REMOVE)
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
