package app.gagachat.feature.chat.presentation

import app.gagachat.core.model.Message
import app.gagachat.core.model.MessageType

internal data class MessageActionCapabilities(
    val canExport: Boolean,
    val canCopy: Boolean,
    val canEdit: Boolean,
    val canDeleteForEveryone: Boolean,
)

internal fun Message.actionCapabilities(currentUserId: String): MessageActionCapabilities {
    val own = currentUserId.isNotBlank() && senderId == currentUserId && !isDeleted
    val export = !isDeleted && !isViewOnce
    return MessageActionCapabilities(export, export && !text.isNullOrBlank(), own && export && type == MessageType.TEXT, own)
}
