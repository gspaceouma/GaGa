package app.gagachat.core.data.preferences

import kotlinx.serialization.json.JsonObject

/**
 * Account-wide messaging defaults, authoritative on the server
 * (`chat_preferences.defaults`).
 *
 * The server — not the device — decides whether a message expires:
 * `trg_messages_disappearing_default` stamps `messages.expires_at` from
 * `chat_preferences.defaults->>'disappearingDefault'`, and
 * `gaga_cleanup_expired_messages()` soft-deletes the expired rows. A Settings
 * Center control that only writes to the local DataStore therefore changes
 * nothing for anyone, which is precisely the bug this seam fixes.
 *
 * This interface exists so [SettingsCenterPreferences] can be unit-tested
 * without a network, matching [AccountPrivacyController].
 */
interface ChatDefaultsController {

    /** Reads the signed-in account's defaults. Empty object when none saved. */
    suspend fun readChatDefaults(): JsonObject

    /** Merges [patch] into the server document and returns the merged result. */
    suspend fun saveChatDefaults(patch: JsonObject): JsonObject
}
