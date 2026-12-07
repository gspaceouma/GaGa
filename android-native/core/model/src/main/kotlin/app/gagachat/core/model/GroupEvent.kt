package app.gagachat.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** A member's answer to a group event invitation. */
@Serializable
enum class EventRsvp {
    @SerialName("going") GOING,
    @SerialName("maybe") MAYBE,
    @SerialName("declined") DECLINED;

    val label: String
        get() = when (this) {
            GOING -> "Going"
            MAYBE -> "Maybe"
            DECLINED -> "Can't go"
        }

    companion object {
        fun fromWire(value: String?): EventRsvp? = when (value?.lowercase()) {
            "going" -> GOING
            "maybe" -> MAYBE
            "declined" -> DECLINED
            else -> null
        }
    }
}

/**
 * A group calendar entry. Times are epoch millis, matching the rest of the
 * domain models; the DTO layer normalises the server's ISO-8601 strings.
 *
 * [rsvps] is keyed by user id. A missing key means "has not answered yet",
 * which is different from an explicit [EventRsvp.DECLINED].
 */
@Serializable
data class GroupEvent(
    val id: String,
    @SerialName("group_id") val groupId: String,
    @SerialName("created_by") val createdBy: String,
    val title: String,
    val description: String? = null,
    @SerialName("starts_at") val startsAt: Long,
    @SerialName("ends_at") val endsAt: Long? = null,
    val location: String? = null,
    val rsvps: Map<String, EventRsvp> = emptyMap(),
    @SerialName("created_at") val createdAt: Long = 0L,
    @SerialName("updated_at") val updatedAt: Long = 0L,
) {
    fun rsvpFor(userId: String): EventRsvp? = rsvps[userId]

    /** True when the event has not started yet at [nowMillis]. */
    fun isUpcoming(nowMillis: Long): Boolean = startsAt > nowMillis

    /** True when [nowMillis] falls inside the event window. */
    fun isHappening(nowMillis: Long): Boolean {
        val end = endsAt ?: return false
        return nowMillis in startsAt..end
    }

    fun count(rsvp: EventRsvp): Int = rsvps.values.count { it == rsvp }

    /**
     * The event window as a single line, e.g. "12 Dec, 18:00 – 20:00". Kept as a
     * pure function so the formatting can be unit-tested without a Context.
     */
    fun timeLabel(formatter: (Long) -> String): String =
        if (endsAt != null) "${formatter(startsAt)} – ${formatter(endsAt)}" else formatter(startsAt)
}
