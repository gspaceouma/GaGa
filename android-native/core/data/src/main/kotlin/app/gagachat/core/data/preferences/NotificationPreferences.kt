package app.gagachat.core.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.gagachat.core.model.ChatNotificationSettings
import app.gagachat.core.model.QuietHours
import app.gagachat.core.network.session.SessionStore
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.serialization.decodeFromString
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import javax.inject.Inject
import javax.inject.Singleton

private val Context.notificationSettingsStore: DataStore<Preferences> by preferencesDataStore(
    name = "gaga_notification_settings",
)

/**
 * Per-conversation notification overrides (Master Spec §C — notifications).
 *
 * Storage is a single JSON object per account rather than one DataStore key per
 * chat. Two reasons:
 *
 *  * a user with 300 chats would otherwise create 300 keys, and every write
 *    would rewrite the whole preference file anyway;
 *  * the notification path needs *all* overrides at once (to answer "is this
 *    chat on mentions-only?"), so a single document is the natural shape.
 *
 * The data is account-scoped and local-only. A custom tone is a device choice —
 * a tablet should not inherit the phone's ringtone — so nothing here is written
 * to Supabase. The permanent `isMuted` flag is *not* stored here: that is account
 * state other devices must observe, and it lives on the conversation row.
 */
@Singleton
class ConversationNotificationPreferences @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sessionStore: SessionStore,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    /** Overrides for one chat, or the all-default value when none are stored. */
    fun observe(conversationId: String): Flow<ChatNotificationSettings> {
        if (conversationId.isBlank()) return flowOf(ChatNotificationSettings())
        return context.notificationSettingsStore.data.map { prefs ->
            val key = storeKey() ?: return@map ChatNotificationSettings()
            decode(prefs[key])[conversationId] ?: ChatNotificationSettings()
        }
    }

    /** Every stored override, keyed by conversation id. */
    fun observeAll(): Flow<Map<String, ChatNotificationSettings>> =
        context.notificationSettingsStore.data.map { prefs ->
            val key = storeKey() ?: return@map emptyMap()
            decode(prefs[key])
        }

    suspend fun set(conversationId: String, settings: ChatNotificationSettings) {
        if (conversationId.isBlank()) return
        val key = storeKey() ?: return
        context.notificationSettingsStore.edit { prefs ->
            val current = decode(prefs[key]).toMutableMap()
            // A row that is back at its defaults is removed rather than stored,
            // so "reset" really resets and the document cannot grow forever.
            if (settings.isDefault) current.remove(conversationId) else current[conversationId] = settings
            prefs[key] = encode(current)
        }
    }

    suspend fun update(
        conversationId: String,
        transform: (ChatNotificationSettings) -> ChatNotificationSettings,
    ) {
        if (conversationId.isBlank()) return
        val key = storeKey() ?: return
        context.notificationSettingsStore.edit { prefs ->
            val current = decode(prefs[key]).toMutableMap()
            val next = transform(current[conversationId] ?: ChatNotificationSettings())
            if (next.isDefault) current.remove(conversationId) else current[conversationId] = next
            prefs[key] = encode(current)
        }
    }

    /** Removes every override for one chat ("Reset to default"). */
    suspend fun clear(conversationId: String) {
        if (conversationId.isBlank()) return
        val key = storeKey() ?: return
        context.notificationSettingsStore.edit { prefs ->
            val current = decode(prefs[key]).toMutableMap()
            current.remove(conversationId)
            prefs[key] = encode(current)
        }
    }

    /**
     * Drops expired timed mutes. Called when the app resumes so a "mute for one
     * hour" set last week cannot linger in the store; reads also defend against
     * it via [ChatNotificationSettings.withoutExpiredMute], this just keeps the
     * document tidy.
     */
    suspend fun pruneExpiredMutes(nowEpochMs: Long) {
        val key = storeKey() ?: return
        context.notificationSettingsStore.edit { prefs ->
            val current = decode(prefs[key])
            val pruned = current.mapValues { (_, settings) -> settings.withoutExpiredMute(nowEpochMs) }
                .filterValues { !it.isDefault }
            if (pruned != current) prefs[key] = encode(pruned)
        }
    }

    /**
     * The DataStore key for the signed-in account, or null when signed out.
     *
     * Returning the typed [Preferences.Key] rather than a raw `String` is what
     * the `prefs[...]` operator requires; a bare String does not compile.
     */
    private fun storeKey(): Preferences.Key<String>? {
        val owner = sessionStore.userId()?.takeIf { it.isNotBlank() } ?: return null
        return stringPreferencesKey(KEY_CONVERSATIONS_PREFIX + owner)
    }

    private fun decode(raw: String?): Map<String, ChatNotificationSettings> {
        if (raw.isNullOrBlank()) return emptyMap()
        return runCatching {
            json.decodeFromString<Map<String, ChatNotificationSettings>>(raw)
        }.getOrDefault(emptyMap())
    }

    private fun encode(value: Map<String, ChatNotificationSettings>): String =
        json.encodeToString(value)

    private companion object {
        const val KEY_CONVERSATIONS_PREFIX = "conversations_"
    }
}

/**
 * Account-wide quiet hours (Do Not Disturb schedule).
 *
 * Stored per account so the schedule follows the user across devices, which is
 * what people expect from "do not disturb between 22:00 and 07:00". The *effect*
 * is still evaluated locally against the device clock, so travelling does not
 * silently shift the window.
 */
@Singleton
class QuietHoursPreferences @Inject constructor(
    @ApplicationContext private val context: Context,
    private val sessionStore: SessionStore,
) {
    private val json = Json {
        ignoreUnknownKeys = true
        encodeDefaults = true
    }

    fun observe(): Flow<QuietHours> = context.notificationSettingsStore.data.map { prefs ->
        val key = storeKey() ?: return@map QuietHours()
        val raw = prefs[key]
        if (raw.isNullOrBlank()) QuietHours()
        else runCatching { json.decodeFromString<QuietHours>(raw) }.getOrDefault(QuietHours()).sanitized()
    }

    suspend fun set(quietHours: QuietHours) {
        val key = storeKey() ?: return
        context.notificationSettingsStore.edit { prefs ->
            prefs[key] = json.encodeToString(quietHours.sanitized())
        }
    }

    suspend fun setEnabled(enabled: Boolean) {
        val key = storeKey() ?: return
        context.notificationSettingsStore.edit { prefs ->
            val current = prefs[key]
                ?.let { runCatching { json.decodeFromString<QuietHours>(it) }.getOrNull() }
                ?: QuietHours()
            prefs[key] = json.encodeToString(current.copy(enabled = enabled).sanitized())
        }
    }

    private fun storeKey(): Preferences.Key<String>? {
        val owner = sessionStore.userId()?.takeIf { it.isNotBlank() } ?: return null
        return stringPreferencesKey(KEY_QUIET_HOURS_PREFIX + owner)
    }

    private companion object {
        const val KEY_QUIET_HOURS_PREFIX = "quiet_hours_"
    }
}
