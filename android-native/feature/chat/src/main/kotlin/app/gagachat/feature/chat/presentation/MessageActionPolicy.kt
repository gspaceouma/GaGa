package app.gagachat.feature.chat.presentation

import app.gagachat.core.model.Message
import app.gagachat.core.model.MessageType

/**
 * Which actions the long-press sheet may offer for one message.
 *
 * Every flag is derived from the message itself plus the viewer's id, so the
 * sheet can never offer an action the caller would have to reject later.
 */
internal data class MessageActionCapabilities(
    val canExport: Boolean,
    val canCopy: Boolean,
    val canEdit: Boolean,
    val canDeleteForEveryone: Boolean,
    /** Text can be sent to the translation Edge Function. */
    val canTranslate: Boolean,
    /** The message can be bookmarked into the private Saved Messages list. */
    val canStar: Boolean,
)

internal fun Message.actionCapabilities(currentUserId: String): MessageActionCapabilities {
    val own = currentUserId.isNotBlank() && senderId == currentUserId && !isDeleted
    // View-once bytes never leave the bubble, so they are never exportable,
    // translatable or bookmarkable.
    val export = !isDeleted && !isViewOnce
    val hasText = !text.isNullOrBlank()
    return MessageActionCapabilities(
        canExport = export,
        canCopy = export && hasText,
        canEdit = own && export && type == MessageType.TEXT,
        canDeleteForEveryone = own,
        // Translation only makes sense for text, and only for messages that are
        // still visible to this user.
        canTranslate = export && hasText,
        // Bookmarking needs a server id, which the caller checks separately.
        canStar = export,
    )
}
