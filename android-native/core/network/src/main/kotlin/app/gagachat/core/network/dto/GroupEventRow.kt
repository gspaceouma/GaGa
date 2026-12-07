package app.gagachat.core.network.dto

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Row returned by `gaga_group_events` / `gaga_group_event_create`.
 *
 * `rsvps` is a jsonb object of `userId -> "going" | "maybe" | "declined"`. It is
 * kept as raw strings here so an unknown future status degrades to "no answer"
 * instead of failing the whole decode.
 */
@Serializable
data class GroupEventRow(
    val id: String,
    @SerialName("group_id") val groupId: String,
    @SerialName("created_by") val createdBy: String,
    val title: String,
    val description: String? = null,
    @SerialName("starts_at") @Serializable(with = EpochMillisSerializer::class) val startsAt: Long? = null,
    @SerialName("ends_at") @Serializable(with = EpochMillisSerializer::class) val endsAt: Long? = null,
    val location: String? = null,
    val rsvps: Map<String, String>? = null,
    @SerialName("created_at") @Serializable(with = EpochMillisSerializer::class) val createdAt: Long? = null,
    @SerialName("updated_at") @Serializable(with = EpochMillisSerializer::class) val updatedAt: Long? = null,
)
