package app.gagachat.core.model

/**
 * A conversation-wide ("shared") pinned message.
 *
 * This is distinct from the two per-user concepts that already exist:
 *  * `chat_user_settings.pinned` — this user's inbox ordering, and
 *  * `saved_messages` — this user's private bookmarks.
 *
 * A shared pin is visible to every participant of the conversation and is
 * authoritative on the server; the local copy is only a cache. Keeping this as
 * a domain model (rather than the Room entity) stops the persistence layer from
 * leaking into the UI layer.
 */
data class PinnedMessage(
    /** Conversation the pin belongs to. */
    val conversationId: String,
    /** Server id of the pinned message. */
    val messageId: String,
    /** User id that created the pin. */
    val pinnedBy: String,
    /** Epoch millis when the pin was created, used for newest-first ordering. */
    val pinnedAt: Long,
)
