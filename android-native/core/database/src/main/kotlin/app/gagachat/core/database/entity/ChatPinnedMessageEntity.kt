package app.gagachat.core.database.entity

import androidx.room.Entity
import androidx.room.Index

/** Local cache of server-authoritative, conversation-wide message pins. */
@Entity(
    tableName = "chat_pinned_messages",
    primaryKeys = ["conversationId", "messageId"],
    indices = [Index(value = ["conversationId", "pinnedAt"])],
)
data class ChatPinnedMessageEntity(
    val conversationId: String,
    val messageId: String,
    val pinnedBy: String,
    val pinnedAt: Long,
)
