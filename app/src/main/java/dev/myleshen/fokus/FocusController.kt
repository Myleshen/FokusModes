package dev.myleshen.fokus

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import kotlin.math.max
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

data class StartOutcome(val failedContacts: List<String>)

@SuppressLint("MissingPermission")
class FocusController private constructor(private val appContext: Context) {

    companion object {
        const val ACTION_END = "dev.myleshen.fokus.END"
        const val ACTION_EXTEND = "dev.myleshen.fokus.EXTEND"
        const val ACTION_PAUSE = "dev.myleshen.fokus.PAUSE"
        const val ACTION_RESUME = "dev.myleshen.fokus.RESUME"
        const val ACTION_ALARM = "dev.myleshen.fokus.ALARM"

        @Volatile
        private var instance: FocusController? = null

        fun get(context: Context): FocusController = instance ?: synchronized(this) {
            instance ?: FocusController(context.applicationContext).also { instance = it }
        }
    }

    private val store = SessionStore(appContext)
    private val contacts = ContactsRepository(appContext)
    private val mutex = Mutex()
    private val notificationManager = appContext.getSystemService(NotificationManager::class.java)
    private val alarmManager = appContext.getSystemService(AlarmManager::class.java)

    val session: Flow<FocusSession?> = store.session
    val allowedContacts: Flow<Set<Long>> = store.allowedContacts
    val endSound: Flow<EndSoundSettings> = store.endSound

    fun hasDndAccess(): Boolean = notificationManager.isNotificationPolicyAccessGranted

    suspend fun setEndSoundEnabled(enabled: Boolean) = store.saveEndSoundEnabled(enabled)

    suspend fun setEndSoundVolume(percent: Int) = store.saveEndSoundVolume(percent)

    suspend fun setEndSoundFile(uri: Uri): Result<Unit> = EndSound.setCustomSound(appContext, uri)

    suspend fun clearEndSoundFile() = EndSound.clearCustomSound(appContext)

    fun previewEndSound() = EndSound.preview(appContext)

    suspend fun start(durationMinutes: Int): Result<StartOutcome> =
        mutex.withLock { startLocked(durationMinutes) }

    private suspend fun startLocked(durationMinutes: Int): Result<StartOutcome> =
        withContext(Dispatchers.IO) {
        EndSound.stop(appContext)
        if (durationMinutes <= 0) {
            return@withContext Result.failure(IllegalArgumentException("Duration must be positive"))
        }
        if (!hasDndAccess()) {
            return@withContext Result.failure(IllegalStateException("Do Not Disturb access is not granted"))
        }
        if (!alarmManager.canScheduleExactAlarms()) {
            return@withContext Result.failure(IllegalStateException("Exact alarms are not allowed"))
        }
        if (store.session.first() != null) {
            return@withContext Result.failure(IllegalStateException("A focus session is already active"))
        }

        val allowed = store.loadAllowedContacts()
        if (allowed.isNotEmpty() && !contacts.hasWritePermission()) {
            return@withContext Result.failure(
                IllegalStateException("Contacts permission is not granted"),
            )
        }

        val changedRawIds = mutableSetOf<Long>()
        val failedContacts = mutableListOf<String>()
        for (contactId in allowed) {
            contacts.star(contactId).fold(
                onSuccess = { change ->
                    changedRawIds += change.changedRawIds
                    if (change.changedRawIds.isNotEmpty()) {
                        store.saveStarredRawIds(store.loadStarredRawIds() + change.changedRawIds)
                    }
                },
                onFailure = { error -> failedContacts += failureName(contactId, error) },
            )
        }

        val currentFilter = notificationManager.currentInterruptionFilter
        val currentPolicy = notificationManager.notificationPolicy
        val snapshot = DndSnapshot.from(currentFilter, currentPolicy)
        val appliedPolicy = NotificationManager.Policy(
            NotificationManager.Policy.PRIORITY_CATEGORY_CALLS or
                NotificationManager.Policy.PRIORITY_CATEGORY_MESSAGES or
                NotificationManager.Policy.PRIORITY_CATEGORY_REPEAT_CALLERS or
                NotificationManager.Policy.PRIORITY_CATEGORY_ALARMS,
            NotificationManager.Policy.PRIORITY_SENDERS_STARRED,
            NotificationManager.Policy.PRIORITY_SENDERS_STARRED,
            NotificationManager.Policy.CONVERSATION_SENDERS_NONE,
            currentPolicy.suppressedVisualEffects,
        )
        val applied = DndSnapshot.from(NotificationManager.INTERRUPTION_FILTER_PRIORITY, appliedPolicy)
        val now = System.currentTimeMillis()
        val totalMs = durationMinutes * 60_000L
        val active = FocusSession(
            startedAt = now,
            endsAt = now + totalMs,
            durationMinutes = durationMinutes,
            totalMs = totalMs,
        )

        store.saveSnapshot(snapshot)
        store.saveApplied(applied)
        store.saveSession(active)

        try {
            notificationManager.notificationPolicy = appliedPolicy
            notificationManager.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        } catch (error: Throwable) {
            runCatching {
                notificationManager.notificationPolicy = snapshot.toPolicy()
                notificationManager.setInterruptionFilter(snapshot.filter)
            }
            if (changedRawIds.isNotEmpty() && contacts.unstar(changedRawIds).isSuccess) {
                store.saveStarredRawIds(store.loadStarredRawIds() - changedRawIds)
            }
            store.clearSession()
            store.clearSnapshot()
            store.clearApplied()
            return@withContext Result.failure(error)
        }

        scheduleEnd(active.endsAt)
        FocusNotification.show(appContext, active)
        FocusService.start(appContext, active.endsAt)
        FocusWidgetProvider.refreshAll(appContext, active)
        FocusTileService.requestUpdate(appContext)
        Result.success(StartOutcome(failedContacts))
    }

    suspend fun stop(): Result<Unit> = mutex.withLock { stopLocked() }

    private suspend fun stopLocked(): Result<Unit> = withContext(Dispatchers.IO) {
        alarmManager.cancel(alarmPendingIntent())
        FocusNotification.cancel(appContext)

        store.clearSession()
        unstarLeftovers()
        val dndRestored = restoreDndIfNeeded()
        if (dndRestored) {
            store.clearSnapshot()
            store.clearApplied()
        }

        FocusService.stop(appContext)
        FocusWidgetProvider.refreshAll(appContext, null)
        FocusTileService.requestUpdate(appContext)
        if (dndRestored) {
            Result.success(Unit)
        } else {
            Result.failure(IllegalStateException("Could not restore settings; try again"))
        }
    }

    suspend fun extend(minutes: Int): Result<Unit> =
        mutex.withLock { extendLocked(minutes) }

    private suspend fun extendLocked(minutes: Int): Result<Unit> = withContext(Dispatchers.IO) {
        if (minutes <= 0) {
            return@withContext Result.failure(IllegalArgumentException("Duration must be positive"))
        }
        val active = store.session.first()
            ?: return@withContext Result.failure(IllegalStateException("No focus session is active"))
        if (active.paused) {
            val remaining = active.remainingMs.coerceAtLeast(0) + minutes * 60_000L
            val updated = active.copy(
                remainingMs = remaining,
                totalMs = active.totalMs.coerceAtLeast(0) + minutes * 60_000L,
            )
            store.saveSession(updated)
            scheduleEnd(System.currentTimeMillis() + remaining)
            FocusNotification.show(appContext, updated)
            FocusService.startPaused(appContext, remaining)
        } else {
            val newEnd = max(System.currentTimeMillis(), active.endsAt) + minutes * 60_000L
            val updated = active.copy(
                endsAt = newEnd,
                totalMs = active.totalMs.coerceAtLeast(0) + minutes * 60_000L,
            )
            store.saveSession(updated)
            scheduleEnd(newEnd)
            FocusNotification.show(appContext, updated)
            FocusService.start(appContext, newEnd)
        }
        FocusWidgetProvider.refreshAll(appContext, store.session.first())
        FocusTileService.requestUpdate(appContext)
        Result.success(Unit)
    }

    suspend fun pause(): Result<Unit> = mutex.withLock { pauseLocked() }

    private suspend fun pauseLocked(): Result<Unit> = withContext(Dispatchers.IO) {
        val active = store.session.first()
            ?: return@withContext Result.failure(IllegalStateException("No focus session is active"))
        if (active.paused) return@withContext Result.success(Unit)

        val remaining = (active.endsAt - System.currentTimeMillis()).coerceAtLeast(0L)
        if (remaining <= 0L) return@withContext stopLocked()

        val updated = active.copy(paused = true, remainingMs = remaining)
        store.saveSession(updated)
        // Watchdog: ends a paused session if the process dies before Resume.
        scheduleEnd(System.currentTimeMillis() + remaining)
        FocusNotification.show(appContext, updated)
        FocusService.startPaused(appContext, remaining)
        FocusWidgetProvider.refreshAll(appContext, updated)
        FocusTileService.requestUpdate(appContext)
        Result.success(Unit)
    }

    suspend fun resume(): Result<Unit> = mutex.withLock { resumeLocked() }

    private suspend fun resumeLocked(): Result<Unit> = withContext(Dispatchers.IO) {
        val active = store.session.first()
            ?: return@withContext Result.failure(IllegalStateException("No focus session is active"))
        if (!active.paused) return@withContext Result.success(Unit)
        if (!hasDndAccess()) {
            return@withContext Result.failure(IllegalStateException("Do Not Disturb access is not granted"))
        }

        val newEnd = System.currentTimeMillis() + active.remainingMs.coerceAtLeast(0L)
        val updated = active.copy(paused = false, endsAt = newEnd, remainingMs = 0L)
        store.saveSession(updated)
        ensureDndApplied()
        scheduleEnd(newEnd)
        FocusNotification.show(appContext, updated)
        FocusService.start(appContext, newEnd)
        FocusWidgetProvider.refreshAll(appContext, updated)
        FocusTileService.requestUpdate(appContext)
        Result.success(Unit)
    }

    suspend fun recover() = mutex.withLock { recoverLocked() }

    private suspend fun recoverLocked() = withContext(Dispatchers.IO) {
        val active = store.session.first()
        FocusTileService.requestUpdate(appContext)
        if (active == null) {
            alarmManager.cancel(alarmPendingIntent())
            unstarLeftovers()
            val restored = restoreDndIfNeeded()
            if (restored) {
                store.clearSnapshot()
                store.clearApplied()
            }
            FocusNotification.cancel(appContext)
            FocusService.stop(appContext)
            FocusWidgetProvider.refreshAll(appContext, null)
            return@withContext
        }

        if (active.paused) {
            val remaining = active.remainingMs.coerceAtLeast(0L)
            if (remaining <= 0L) {
                stopLocked()
                return@withContext
            }
            scheduleEnd(System.currentTimeMillis() + remaining)
            restarAllowed()
            if (hasDndAccess()) {
                ensureDndApplied()
                FocusNotification.show(appContext, active)
                FocusService.startPaused(appContext, remaining)
            }
            FocusWidgetProvider.refreshAll(appContext, active)
            return@withContext
        }

        if (System.currentTimeMillis() >= active.endsAt) {
            stopLocked()
        } else {
            scheduleEnd(active.endsAt)
            restarAllowed()
            if (hasDndAccess()) {
                ensureDndApplied()
                FocusNotification.show(appContext, active)
                FocusService.start(appContext, active.endsAt)
            }
            FocusWidgetProvider.refreshAll(appContext, active)
        }
    }

    suspend fun setPersonAllowed(contactId: Long, allowed: Boolean): Result<Unit> =
        mutex.withLock { setPersonAllowedLocked(contactId, allowed) }

    private suspend fun setPersonAllowedLocked(contactId: Long, allowed: Boolean): Result<Unit> =
        withContext(Dispatchers.IO) {
            val allowedIds = store.loadAllowedContacts()
            if (store.session.first() == null) {
                store.saveAllowedContacts(if (allowed) allowedIds + contactId else allowedIds - contactId)
                return@withContext Result.success(Unit)
            }

            if (allowed) {
                val change = contacts.star(contactId)
                    .getOrElse { return@withContext Result.failure(it) }
                if (change.changedRawIds.isNotEmpty()) {
                    store.saveStarredRawIds(store.loadStarredRawIds() + change.changedRawIds)
                }
                store.saveAllowedContacts(allowedIds + contactId)
            } else {
                val owned = contacts.rawIdsForContact(contactId) intersect store.loadStarredRawIds()
                if (owned.isNotEmpty()) {
                    contacts.unstar(owned).getOrElse { return@withContext Result.failure(it) }
                }
                store.saveStarredRawIds(store.loadStarredRawIds() - owned)
                store.saveAllowedContacts(allowedIds - contactId)
            }
            Result.success(Unit)
        }

    suspend fun onAlarm() = mutex.withLock { onAlarmLocked() }

    private suspend fun onAlarmLocked() = withContext(Dispatchers.IO) {
        val active = store.session.first() ?: return@withContext
        if (active.paused || System.currentTimeMillis() >= active.endsAt) {
            stopLocked()
            EndSound.play(appContext)
        } else {
            scheduleEnd(active.endsAt)
        }
    }

    private suspend fun restarAllowed() {
        if (!contacts.hasWritePermission()) return
        for (contactId in store.loadAllowedContacts()) {
            contacts.star(contactId).getOrNull()?.let { change ->
                if (change.changedRawIds.isNotEmpty()) {
                    store.saveStarredRawIds(store.loadStarredRawIds() + change.changedRawIds)
                }
            }
        }
    }

    private suspend fun restoreDndIfNeeded(): Boolean {
        val snapshot = store.loadSnapshot() ?: return true
        val applied = store.loadApplied() ?: return true
        if (!isUnchangedSinceStart(snapshot, applied)) return true
        return runCatching {
            notificationManager.notificationPolicy = snapshot.toPolicy()
            notificationManager.setInterruptionFilter(snapshot.filter)
        }.isSuccess
    }

    private suspend fun ensureDndApplied() {
        val applied = store.loadApplied() ?: return
        if (notificationManager.currentInterruptionFilter == applied.filter &&
            policyMatches(notificationManager.notificationPolicy, applied)
        ) {
            return
        }
        runCatching {
            notificationManager.notificationPolicy = applied.toPolicy()
            notificationManager.setInterruptionFilter(applied.filter)
        }
    }

    // ColorOS keeps our policy as an implicit zen rule, so getNotificationPolicy()
    // can return either the applied policy or the pre-session snapshot. Only skip
    // the restore when the filter or policy was changed to something else.
    private fun isUnchangedSinceStart(snapshot: DndSnapshot, applied: DndSnapshot): Boolean {
        if (notificationManager.currentInterruptionFilter != applied.filter) return false
        val policy = notificationManager.notificationPolicy
        return policyMatches(policy, applied) || policyMatches(policy, snapshot)
    }

    // Keeps the recorded stars when unstaring fails so the next recover can retry.
    private suspend fun unstarLeftovers() {
        val starred = store.loadStarredRawIds()
        if (starred.isEmpty()) return
        if (contacts.unstar(starred).isSuccess) {
            store.clearStarredRawIds()
        }
    }

    private fun failureName(contactId: Long, error: Throwable): String =
        error.message
            ?.substringAfter("Could not allow ", "")
            ?.substringBeforeLast(" (read-only contact)")
            ?.ifEmpty { null }
            ?: "Contact $contactId"

    private fun policyMatches(policy: NotificationManager.Policy, snapshot: DndSnapshot): Boolean =
        policy.priorityCategories == snapshot.categories &&
            policy.priorityCallSenders == snapshot.callSenders &&
            policy.priorityMessageSenders == snapshot.messageSenders &&
            policy.priorityConversationSenders == snapshot.conversationSenders &&
            policy.suppressedVisualEffects == snapshot.suppressedEffects

    private fun scheduleEnd(endsAt: Long) {
        val pendingIntent = alarmPendingIntent()
        runCatching {
            try {
                // ColorOS rewrites setExactAndAllowWhileIdle into a 0.75×futurity window.
                // setAlarmClock is the only API it delivers exactly on this build.
                alarmManager.setAlarmClock(
                    AlarmManager.AlarmClockInfo(endsAt, showIntent()),
                    pendingIntent,
                )
            } catch (error: Exception) {
                if (alarmManager.canScheduleExactAlarms()) {
                    alarmManager.setExactAndAllowWhileIdle(
                        AlarmManager.RTC_WAKEUP,
                        endsAt,
                        pendingIntent,
                    )
                } else {
                    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endsAt, pendingIntent)
                }
            }
        }
    }

    private fun showIntent(): PendingIntent = PendingIntent.getActivity(
        appContext,
        4,
        Intent(appContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    private fun alarmPendingIntent(): PendingIntent = PendingIntent.getBroadcast(
        appContext,
        1,
        Intent(appContext, FocusAlarmReceiver::class.java).setAction(ACTION_ALARM),
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
}
