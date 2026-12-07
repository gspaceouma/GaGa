package app.gagachat.core.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonObject

/**
 * PostgREST row DTOs. These mirror the LIVE Supabase table columns and are
 * mapped to domain models in the data layer.
 *
 * Live tables: users, chats, messages, chat_reads, call_history, device_tokens,
 * blocked_users. Timestamps arrive as ISO-8601 strings and are normalised to
 * epoch millis via [EpochMillisSerializer].
 */

@Serializable
data class UserRow(
    val id: String,
    @SerialName("name") val name: String? = null,
    @SerialName("display_name") val displayName: String? = null,
    val username: String? = null,
    val avatar: String? = null,
    @SerialName("cover_image") val coverImage: String? = null,
    /**
     * Separate cover *video* column. The backend keeps photo and video covers in
     * two distinct columns (`cover_image` / `cover_video`); writing a video URL
     * into `cover_image` (the old behaviour) is why cover videos never rendered.
     */
    @SerialName("cover_video") val coverVideo: String? = null,
    val phone: String? = null,
    val email: String? = null,
    val bio: String? = null,
    val status: String? = null,
    @SerialName("status_message") val statusMessage: String? = null,
    val location: String? = null,
    val website: String? = null,
    @SerialName("is_verified") val isVerified: Boolean? = null,
    @SerialName("is_premium") val isPremium: Boolean? = null,
    /**
     * The LIVE `users` table stores social graph as `text[]` arrays (not counts),
     * so these MUST be typed as lists. Typing them as `Int?` made every
     * `select=*` user fetch fail with a JsonDecodingException ("Expected numeric
     * literal at path: $[0].followers") — which silently broke remote identity
     * resolution app-wide (users fell back to "Unknown User"/raw ids).
     */
    val followers: List<String>? = null,
    val following: List<String>? = null,
    val friends: List<String>? = null,
    @SerialName("friend_count") val friendCount: Int? = null,
    @SerialName("last_seen") @Serializable(with = EpochMillisSerializer::class) val lastSeen: Long? = null,
    @SerialName("created_at") @Serializable(with = EpochMillisSerializer::class) val createdAt: Long? = null,
    @SerialName("updated_at") @Serializable(with = EpochMillisSerializer::class) val updatedAt: Long? = null,
)

@Serializable
data class ConversationRow(
    val id: String,
    val type: String? = null,
    @SerialName("name") val title: String? = null,
    val avatar: String? = null,
    val description: String? = null,
    val participants: List<String>? = null,
    val admins: List<String>? = null,
    @SerialName("created_by") val createdBy: String? = null,
    @SerialName("last_message") val lastMessagePreview: String? = null,
    @SerialName("last_message_sender_id") val lastMessageSenderId: String? = null,
    @SerialName("unread_count") val unreadCount: Int? = null,
    @SerialName("is_muted") val isMuted: Boolean? = null,
    @SerialName("pinned") val isPinned: Boolean? = null,
    @SerialName("archived") val isArchived: Boolean? = null,
    @SerialName("invite_code") val inviteCode: String? = null,
    @SerialName("announcements_only") val announcementsOnly: Boolean? = null,
    @SerialName("updated_at") @Serializable(with = EpochMillisSerializer::class) val updatedAt: Long? = null,
    @SerialName("created_at") @Serializable(with = EpochMillisSerializer::class) val createdAt: Long? = null,
)

/** Insert payload for a new chat/conversation. */
@Serializable
data class ConversationInsert(
    val id: String,
    val type: String,
    val participants: List<String>,
    @SerialName("name") val title: String? = null,
    val avatar: String? = null,
    val description: String? = null,
    @SerialName("created_by") val createdBy: String? = null,
    val admins: List<String>? = null,
)

@Serializable
data class MessageRow(
    val id: String,
    @SerialName("local_id") val clientMessageId: String? = null,
    @SerialName("chat_id") val conversationId: String,
    @SerialName("sender_id") val senderId: String,
    val type: String? = null,
    @SerialName("content") val text: String? = null,
    @SerialName("media_url") val mediaUrl: String? = null,
    @SerialName("media_urls") val mediaUrls: List<String>? = null,
    @SerialName("reply_to") val replyToMessageId: String? = null,
    @SerialName("reactions") val reactions: JsonObject? = null,
    @SerialName("forwarded_from") val forwardedFrom: String? = null,
    @SerialName("delivery_status") val deliveryStatus: String? = null,
    @SerialName("destroyed") val destroyed: Boolean? = null,
    @SerialName("metadata") val metadata: JsonObject? = null,
    @SerialName("created_at") @Serializable(with = EpochMillisSerializer::class) val createdAt: Long? = null,
    @SerialName("updated_at") @Serializable(with = EpochMillisSerializer::class) val updatedAt: Long? = null,
)

/**
 * Insert payload for a new message. `local_id` is the client idempotency key.
 * PostgREST cannot target the partial unique index on `local_id`, so idempotency
 * is enforced client-side (GET by local_id before POST).
 */
@Serializable
data class MessageInsert(
    @SerialName("local_id") val clientMessageId: String,
    @SerialName("chat_id") val conversationId: String,
    @SerialName("sender_id") val senderId: String,
    val type: String,
    @SerialName("content") val text: String? = null,
    @SerialName("media_url") val mediaUrl: String? = null,
    @SerialName("media_urls") val mediaUrls: List<String>? = null,
    @SerialName("reply_to") val replyToMessageId: String? = null,
    @SerialName("forwarded_from") val forwardedFrom: String? = null,
    val metadata: JsonObject? = null,
)

/** Read cursor row (chat_reads). UNIQUE(chat_id, user_id) allows upsert. */
@Serializable
data class ChatReadRow(
    @SerialName("chat_id") val chatId: String,
    @SerialName("user_id") val userId: String,
    @SerialName("last_read_message_id") val lastReadMessageId: String? = null,
    @SerialName("last_read_at") @Serializable(with = EpochMillisSerializer::class) val lastReadAt: Long? = null,
)

/**
 * Call history row (`public.call_history`).
 *
 * Keep this DTO aligned with the live Supabase schema. In particular, `chat_id`,
 * `room_id`, and `started_at` are real server columns and form the durable call
 * correlation contract used by Android, notifications, the LiveKit room name and
 * chat call-event history.
 *
 * `duration` is stored server-side in **seconds**; the domain model uses
 * milliseconds and converts at the mapper boundary.
 */
@Serializable
data class CallHistoryRow(
    val id: String,
    @SerialName("chat_id") val conversationId: String? = null,
    @SerialName("caller_id") val callerId: String,
    @SerialName("callee_id") val calleeId: String? = null,
    val type: String? = null,
    val status: String? = null,
    /** Server duration in seconds. */
    val duration: Long? = null,
    @SerialName("participant_ids") val participantIds: List<String>? = null,
    @SerialName("room_id") val roomId: String? = null,
    @SerialName("started_at") @Serializable(with = EpochMillisSerializer::class) val startedAt: Long? = null,
    @SerialName("ended_at") @Serializable(with = EpochMillisSerializer::class) val endedAt: Long? = null,
    @SerialName("created_at") @Serializable(with = EpochMillisSerializer::class) val createdAt: Long? = null,
)


/** Response from the authenticated `create-call` Edge Function. */
@Serializable
data class CreateCallResponse(
    @SerialName("call_id") val callId: String,
    @SerialName("room_id") val roomId: String,
    val status: String,
    @SerialName("caller_id") val callerId: String,
    @SerialName("callee_id") val calleeId: String,
    @SerialName("call_type") val callType: String,
)

/**
 * Server-issued LiveKit access token (JWT) for a single call room.
 *
 * The LiveKit API key/secret live only inside the `livekit-token` Supabase Edge
 * Function; the client receives a short-lived, room-scoped token it can hand
 * straight to `Room.connect(url, token)`.
 */
@Serializable
data class LiveKitTokenResponse(
    /** Signed LiveKit JWT granting join rights to [room]. */
    val token: String,
    /** WebSocket signalling URL, e.g. `wss://<project>.livekit.cloud`. */
    val url: String,
    /** Room name the token is scoped to (the call id). */
    val room: String,
    /** Participant identity the token was minted for. */
    val identity: String,
    @SerialName("expires_at") val expiresAt: Long = 0L,
)

/**
 * Device row for the LIVE `user_devices` table. `device_id` is NOT NULL on the
 * server, so the caller must always supply a stable per-install identifier
 * (ANDROID_ID). Dedupe client-side on (user_id, device_id).
 */
@Serializable
data class DeviceRow(
    val id: String? = null,
    @SerialName("user_id") val userId: String,
    @SerialName("device_id") val deviceId: String,
    @SerialName("push_token") val pushToken: String? = null,
    val platform: String = "android",
    @SerialName("device_name") val deviceName: String? = null,
    @SerialName("app_version") val appVersion: String? = null,
    @SerialName("last_seen_at") @Serializable(with = EpochMillisSerializer::class) val lastSeenAt: Long? = null,
)

/** Block row (blocked_users). UNIQUE(blocker_id, blocked_id) allows upsert. */
@Serializable
data class BlockRow(
    val id: String? = null,
    @SerialName("blocker_id") val ownerId: String,
    @SerialName("blocked_id") val targetId: String,
    val reason: String? = null,
    @SerialName("created_at") @Serializable(with = EpochMillisSerializer::class) val createdAt: Long? = null,
)
