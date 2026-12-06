package app.gagachat.core.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.gagachat.core.common.di.ApplicationScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

private val Context.draftDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "gaga_drafts",
)

/**
 * Per-conversation composer drafts (Master Spec §6 — composer).
 *
 * Keeps each chat's unsent text so switching between conversations — or leaving
 * a chat and coming back — never loses what the user was typing. A blank value
 * removes the entry, and [clear] is called once a message is actually sent.
 *
 * The store used to be **in-memory only**, so every draft vanished on process
 * death: a low-memory kill while the user was switching apps to copy something
 * silently threw away a half-written message. Drafts are now written through to
 * a dedicated DataStore and rehydrated at start-up.
 *
 * Reads stay synchronous ([draft], [all]) because the composer needs a value on
 * the first frame; the in-memory map is the cache and DataStore is the durable
 * copy. Hydration is asynchronous, so consumers that must not miss a restored
 * draft should follow [all] instead of reading once.
 */
@Singleton
class DraftStore @Inject constructor(
    @ApplicationContext private val context: Context,
    @ApplicationScope private val applicationScope: CoroutineScope,
) {

    private val drafts = MutableStateFlow<Map<String, String>>(emptyMap())

    /** Every live draft, keyed by conversation id (useful for a future drafts list). */
    val all: StateFlow<Map<String, String>> = drafts.asStateFlow()

    init {
        applicationScope.launch {
            // Hydrate once instead of collecting forever: this class is the only
            // writer, and a live collector could momentarily push an older value
            // back into memory while the user is still typing.
            val restored = runCatching {
                context.draftDataStore.data.first().asMap().mapNotNull { (key, value) ->
                    val text = value as? String
                    if (text.isNullOrBlank()) null else key.name.removePrefix(PREFIX) to text
                }.toMap()
            }.getOrDefault(emptyMap())
            if (restored.isNotEmpty()) {
                drafts.update { current -> restored + current }
            }
        }
    }

    fun draft(conversationId: String): String =
        if (conversationId.isBlank()) "" else drafts.value[conversationId].orEmpty()

    fun set(conversationId: String, text: String) {
        if (conversationId.isBlank()) return
        drafts.update { current ->
            if (text.isBlank()) current - conversationId else current + (conversationId to text)
        }
        applicationScope.launch {
            runCatching {
                context.draftDataStore.edit { prefs ->
                    if (text.isBlank()) prefs.remove(keyFor(conversationId))
                    else prefs[keyFor(conversationId)] = text
                }
            }
        }
    }

    fun clear(conversationId: String) {
        if (conversationId.isBlank()) return
        drafts.update { it - conversationId }
        applicationScope.launch {
            runCatching { context.draftDataStore.edit { it.remove(keyFor(conversationId)) } }
        }
    }

    /**
     * Drops every draft on the device.
     *
     * Called when a session ends: drafts are keyed by conversation id, and
     * conversation ids are shared across accounts on the same device, so leaving
     * them behind let the next person to sign in find the previous user's
     * half-written messages waiting in the composer.
     */
    fun clearAll() {
        drafts.value = emptyMap()
        applicationScope.launch {
            runCatching { context.draftDataStore.edit { it.clear() } }
        }
    }

    private fun keyFor(conversationId: String) = stringPreferencesKey("$PREFIX$conversationId")

    private companion object {
        const val PREFIX = "draft_"
    }
}
