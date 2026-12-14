package dev.myleshen.fokus

import android.content.Context
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.focusDataStore by preferencesDataStore(
    name = "focus",
    corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
)

class SessionStore(private val context: Context) {

    private object Keys {
        val STARTED_AT = longPreferencesKey("started_at")
        val ENDS_AT = longPreferencesKey("ends_at")
        val DURATION = intPreferencesKey("duration")
        val TOTAL_MS = longPreferencesKey("total_ms")
        val PAUSED = booleanPreferencesKey("paused")
        val REMAINING = longPreferencesKey("remaining_ms")

        val SNAP_FILTER = intPreferencesKey("snap_filter")
        val SNAP_CATEGORIES = intPreferencesKey("snap_categories")
        val SNAP_CALL = intPreferencesKey("snap_call")
        val SNAP_MSG = intPreferencesKey("snap_msg")
        val SNAP_CONV = intPreferencesKey("snap_conv")
        val SNAP_EFFECTS = intPreferencesKey("snap_effects")

        val APPLIED_FILTER = intPreferencesKey("applied_filter")
        val APPLIED_CATEGORIES = intPreferencesKey("applied_categories")
        val APPLIED_CALL = intPreferencesKey("applied_call")
        val APPLIED_MSG = intPreferencesKey("applied_msg")
        val APPLIED_CONV = intPreferencesKey("applied_conv")
        val APPLIED_EFFECTS = intPreferencesKey("applied_effects")

        val ALLOWED_CONTACTS = stringSetPreferencesKey("allowed_contacts")
        val STARRED_RAW = stringSetPreferencesKey("starred_raw")

        val END_SOUND_ENABLED = booleanPreferencesKey("end_sound_enabled")
        val END_SOUND_VOLUME = intPreferencesKey("end_sound_volume")
        val END_SOUND_PATH = stringPreferencesKey("end_sound_path")
    }

    val session: Flow<FocusSession?> = context.focusDataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { prefs ->
            val startedAt = prefs[Keys.STARTED_AT]
            val endsAt = prefs[Keys.ENDS_AT]
            val duration = prefs[Keys.DURATION]
            if (startedAt != null && endsAt != null && duration != null) {
                FocusSession(
                    startedAt = startedAt,
                    endsAt = endsAt,
                    durationMinutes = duration,
                    totalMs = prefs[Keys.TOTAL_MS] ?: duration * 60_000L,
                    paused = prefs[Keys.PAUSED] ?: false,
                    remainingMs = prefs[Keys.REMAINING] ?: 0L,
                )
            } else {
                null
            }
        }

    suspend fun saveSession(session: FocusSession) {
        context.focusDataStore.edit { prefs ->
            prefs[Keys.STARTED_AT] = session.startedAt
            prefs[Keys.ENDS_AT] = session.endsAt
            prefs[Keys.DURATION] = session.durationMinutes
            prefs[Keys.TOTAL_MS] = session.totalMs
            prefs[Keys.PAUSED] = session.paused
            prefs[Keys.REMAINING] = session.remainingMs
        }
    }

    suspend fun clearSession() {
        context.focusDataStore.edit { prefs ->
            prefs.remove(Keys.STARTED_AT)
            prefs.remove(Keys.ENDS_AT)
            prefs.remove(Keys.DURATION)
            prefs.remove(Keys.TOTAL_MS)
            prefs.remove(Keys.PAUSED)
            prefs.remove(Keys.REMAINING)
        }
    }

    suspend fun loadSnapshot(): DndSnapshot? = readDnd(
        context.focusDataStore.data.first(),
        Keys.SNAP_FILTER,
        Keys.SNAP_CATEGORIES,
        Keys.SNAP_CALL,
        Keys.SNAP_MSG,
        Keys.SNAP_CONV,
        Keys.SNAP_EFFECTS,
    )

    suspend fun saveSnapshot(snapshot: DndSnapshot) {
        context.focusDataStore.edit { prefs ->
            prefs[Keys.SNAP_FILTER] = snapshot.filter
            prefs[Keys.SNAP_CATEGORIES] = snapshot.categories
            prefs[Keys.SNAP_CALL] = snapshot.callSenders
            prefs[Keys.SNAP_MSG] = snapshot.messageSenders
            prefs[Keys.SNAP_CONV] = snapshot.conversationSenders
            prefs[Keys.SNAP_EFFECTS] = snapshot.suppressedEffects
        }
    }

    suspend fun clearSnapshot() {
        context.focusDataStore.edit { prefs ->
            prefs.remove(Keys.SNAP_FILTER)
            prefs.remove(Keys.SNAP_CATEGORIES)
            prefs.remove(Keys.SNAP_CALL)
            prefs.remove(Keys.SNAP_MSG)
            prefs.remove(Keys.SNAP_CONV)
            prefs.remove(Keys.SNAP_EFFECTS)
        }
    }

    suspend fun loadApplied(): DndSnapshot? = readDnd(
        context.focusDataStore.data.first(),
        Keys.APPLIED_FILTER,
        Keys.APPLIED_CATEGORIES,
        Keys.APPLIED_CALL,
        Keys.APPLIED_MSG,
        Keys.APPLIED_CONV,
        Keys.APPLIED_EFFECTS,
    )

    suspend fun saveApplied(snapshot: DndSnapshot) {
        context.focusDataStore.edit { prefs ->
            prefs[Keys.APPLIED_FILTER] = snapshot.filter
            prefs[Keys.APPLIED_CATEGORIES] = snapshot.categories
            prefs[Keys.APPLIED_CALL] = snapshot.callSenders
            prefs[Keys.APPLIED_MSG] = snapshot.messageSenders
            prefs[Keys.APPLIED_CONV] = snapshot.conversationSenders
            prefs[Keys.APPLIED_EFFECTS] = snapshot.suppressedEffects
        }
    }

    suspend fun clearApplied() {
        context.focusDataStore.edit { prefs ->
            prefs.remove(Keys.APPLIED_FILTER)
            prefs.remove(Keys.APPLIED_CATEGORIES)
            prefs.remove(Keys.APPLIED_CALL)
            prefs.remove(Keys.APPLIED_MSG)
            prefs.remove(Keys.APPLIED_CONV)
            prefs.remove(Keys.APPLIED_EFFECTS)
        }
    }

    val allowedContacts: Flow<Set<Long>> = context.focusDataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { prefs -> prefs[Keys.ALLOWED_CONTACTS].toLongIds() }

    suspend fun saveAllowedContacts(ids: Set<Long>) {
        context.focusDataStore.edit { prefs ->
            prefs[Keys.ALLOWED_CONTACTS] = ids.mapTo(mutableSetOf()) { it.toString() }
        }
    }

    suspend fun loadAllowedContacts(): Set<Long> =
        context.focusDataStore.data.first()[Keys.ALLOWED_CONTACTS].toLongIds()

    suspend fun saveStarredRawIds(ids: Set<Long>) {
        context.focusDataStore.edit { prefs ->
            prefs[Keys.STARRED_RAW] = ids.mapTo(mutableSetOf()) { it.toString() }
        }
    }

    suspend fun loadStarredRawIds(): Set<Long> =
        context.focusDataStore.data.first()[Keys.STARRED_RAW].toLongIds()

    suspend fun clearStarredRawIds() {
        context.focusDataStore.edit { prefs -> prefs.remove(Keys.STARRED_RAW) }
    }

    val endSound: Flow<EndSoundSettings> = context.focusDataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { prefs ->
            EndSoundSettings(
                enabled = prefs[Keys.END_SOUND_ENABLED] ?: true,
                volumePercent = prefs[Keys.END_SOUND_VOLUME] ?: 50,
                customPath = prefs[Keys.END_SOUND_PATH],
            )
        }

    suspend fun loadEndSound(): EndSoundSettings = endSound.first()

    suspend fun saveEndSoundEnabled(enabled: Boolean) {
        context.focusDataStore.edit { prefs -> prefs[Keys.END_SOUND_ENABLED] = enabled }
    }

    suspend fun saveEndSoundVolume(percent: Int) {
        context.focusDataStore.edit { prefs ->
            prefs[Keys.END_SOUND_VOLUME] = percent.coerceIn(10, 100)
        }
    }

    suspend fun saveEndSoundPath(path: String?) {
        context.focusDataStore.edit { prefs ->
            if (path == null) {
                prefs.remove(Keys.END_SOUND_PATH)
            } else {
                prefs[Keys.END_SOUND_PATH] = path
            }
        }
    }

    private fun Set<String>?.toLongIds(): Set<Long> =
        orEmpty().mapNotNullTo(mutableSetOf()) { it.toLongOrNull() }

    private fun readDnd(
        prefs: Preferences,
        filterKey: Preferences.Key<Int>,
        categoriesKey: Preferences.Key<Int>,
        callKey: Preferences.Key<Int>,
        messageKey: Preferences.Key<Int>,
        conversationKey: Preferences.Key<Int>,
        effectsKey: Preferences.Key<Int>,
    ): DndSnapshot? {
        val filter = prefs[filterKey] ?: return null
        val categories = prefs[categoriesKey] ?: return null
        val call = prefs[callKey] ?: return null
        val message = prefs[messageKey] ?: return null
        val conversation = prefs[conversationKey] ?: return null
        val effects = prefs[effectsKey] ?: return null
        return DndSnapshot(filter, categories, call, message, conversation, effects)
    }
}
