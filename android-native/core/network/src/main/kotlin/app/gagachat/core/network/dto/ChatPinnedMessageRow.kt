package app.gagachat.core.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** Shared, conversation-level pin returned by gaga_list_pinned_messages. */
@Serializable
data class ChatPinnedMessageRow(
    @SerialName("message_id") val messageId: String,
    @SerialName("pinned_by") val pinnedBy: String,
    @SerialName("pinned_at") @Serializable(with = EpochMillisSerializer::class) val pinnedAt: Long? = null,
)
