package app.gagachat.core.model

/** A group must never inherit profile/block/remove actions for an arbitrary member. */
fun Conversation.directPeerId(currentUserId: String): String? {
    if (type != ConversationType.DIRECT || currentUserId.isBlank() ||
        members.none { it.userId == currentUserId }) return null
    return members.firstOrNull { it.userId.isNotBlank() && it.userId != currentUserId }?.userId
}
