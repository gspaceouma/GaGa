package app.gagachat.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import java.time.DayOfWeek
import java.time.LocalTime
import java.time.ZonedDateTime

/**
 * Account-wide "Do Not Disturb" schedule (Master Spec §C — notifications).
 *
 * GaGa deliberately does not reuse Android's own DND state as the only switch:
 * the platform setting is global to the device and cannot express "mute chat
 * messages overnight but still ring for calls from my favourites". This type is
 * the app-level schedule, evaluated by [QuietHoursPolicy] before a notification
 * is posted, so the behaviour is identical on Samsung, Xiaomi, Oppo, Vivo and
 * Pixel even though their DND implementations differ.
 *
 * The window is expressed in minutes from midnight rather than a time string so
 * there is no parsing, no locale dependency and no ambiguity between 12h and 24h
 * input. Days are ISO-8601 day numbers (Monday = 1 … Sunday = 7) for the same
 * reason: a stable, serializable identity that does not depend on the device
 * locale's first day of week.
 */
@Serializable
data class QuietHours(
    val enabled: Boolean = false,
    /** Minute of day (0..1439) at which the quiet window opens. */
    @SerialName("start_minute") val startMinuteOfDay: Int = DEFAULT_START_MINUTE,
    /** Minute of day (0..1439) at which the quiet window closes. */
    @SerialName("end_minute") val endMinuteOfDay: Int = DEFAULT_END_MINUTE,
    /**
     * ISO day numbers the window applies to. The day is the day the window
     * *opens*, which is what a user means by "Friday night": a 22:00→07:00
     * window on Friday covers Friday 22:00 through Saturday 07:00.
     */
    @SerialName("days") val days: Set<Int> = ALL_DAYS,
    /** Favourites keep notifying even during the window. */
    @SerialName("allow_favorites") val allowFavorites: Boolean = true,
    /** Incoming calls ring even during the window (messages stay silent). */
    @SerialName("calls_still_ring") val callsStillRing: Boolean = true,
) {
    /** True when the window is switched off or degenerate (start == end). */
    val isInactive: Boolean
        get() = !enabled || startMinuteOfDay == endMinuteOfDay || days.isEmpty()

    /** True when the window crosses midnight (e.g. 22:00 → 07:00). */
    val crossesMidnight: Boolean
        get() = startMinuteOfDay > endMinuteOfDay

    /** Minutes covered by the window, used for the settings summary text. */
    val durationMinutes: Int
        get() = when {
            startMinuteOfDay == endMinuteOfDay -> 0
            crossesMidnight -> (MINUTES_PER_DAY - startMinuteOfDay) + endMinuteOfDay
            else -> endMinuteOfDay - startMinuteOfDay
        }

    /**
     * Clamps out-of-range values that could arrive from an old or hand-edited store.
     *
     * An **empty** day set is meaningful, not missing: the settings screen lets the
     * user deselect every day, and its own copy says "No days selected — quiet
     * hours never apply". Rewriting that to [ALL_DAYS] would silently turn the
     * schedule back on for the whole week, which is the opposite of what the user
     * asked for. Only a set that was non-empty but entirely out of range is
     * treated as corruption and reset to every day.
     */
    fun sanitized(): QuietHours {
        val validDays = days.filter { it in 1..7 }.toSet()
        return copy(
            startMinuteOfDay = startMinuteOfDay.coerceIn(0, MINUTES_PER_DAY - 1),
            endMinuteOfDay = endMinuteOfDay.coerceIn(0, MINUTES_PER_DAY - 1),
            days = if (validDays.isEmpty() && days.isNotEmpty()) ALL_DAYS else validDays,
        )
    }

    companion object {
        const val MINUTES_PER_DAY = 24 * 60
        const val DEFAULT_START_MINUTE = 22 * 60
        const val DEFAULT_END_MINUTE = 7 * 60
        val ALL_DAYS: Set<Int> = (1..7).toSet()
        val WEEKDAYS: Set<Int> = (1..5).toSet()
        val WEEKEND: Set<Int> = setOf(6, 7)

        fun fromTimes(start: LocalTime, end: LocalTime): QuietHours = QuietHours(
            startMinuteOfDay = start.hour * 60 + start.minute,
            endMinuteOfDay = end.hour * 60 + end.minute,
        )
    }
}

/**
 * Pure resolver for [QuietHours]. No Android, no I/O, no clock of its own — the
 * caller passes the instant and the zone, which makes the whole thing testable
 * and keeps the notification path free of hidden time reads.
 */
object QuietHoursPolicy {

    /** True when [now] falls inside the configured window. */
    fun isWithinWindow(quietHours: QuietHours, now: ZonedDateTime): Boolean {
        val schedule = quietHours.sanitized()
        if (schedule.isInactive) return false
        val minute = now.hour * 60 + now.minute
        val today = isoDayNumber(now.dayOfWeek)
        return if (schedule.crossesMidnight) {
            when {
                // Evening leg: the window opened earlier today.
                minute >= schedule.startMinuteOfDay -> today in schedule.days
                // Morning leg: the window opened yesterday.
                minute < schedule.endMinuteOfDay -> previousIsoDay(today) in schedule.days
                else -> false
            }
        } else {
            minute >= schedule.startMinuteOfDay &&
                minute < schedule.endMinuteOfDay &&
                today in schedule.days
        }
    }

    /**
     * Whether a *message* notification for this conversation must be suppressed.
     *
     * [isFavorite] is the caller's already-resolved answer to "is this sender or
     * group in the user's favourites"; the policy does not look it up itself so
     * the notification path stays synchronous and allocation-free.
     */
    fun suppressesMessage(quietHours: QuietHours, now: ZonedDateTime, isFavorite: Boolean): Boolean {
        if (!isWithinWindow(quietHours, now)) return false
        if (quietHours.allowFavorites && isFavorite) return false
        return true
    }

    /**
     * Whether an *incoming call* must be silenced. Calls are treated separately
     * because "do not disturb" almost never means "let me miss an emergency".
     */
    fun suppressesCall(quietHours: QuietHours, now: ZonedDateTime, isFavorite: Boolean): Boolean {
        if (quietHours.callsStillRing) return false
        return suppressesMessage(quietHours, now, isFavorite)
    }

    /**
     * The next instant at which the window closes, or null when the window is
     * inactive. Used by the settings screen to say "Quiet until 07:00" and by
     * tests to prove the overnight arithmetic.
     */
    fun nextEnd(quietHours: QuietHours, now: ZonedDateTime): ZonedDateTime? {
        val schedule = quietHours.sanitized()
        if (schedule.isInactive) return null
        val endMinute = schedule.endMinuteOfDay
        var candidate = now
            .withHour(endMinute / 60)
            .withMinute(endMinute % 60)
            .withSecond(0)
            .withNano(0)
        if (!candidate.isAfter(now)) candidate = candidate.plusDays(1)
        // Walk forward until the candidate day is actually covered by the mask.
        repeat(8) {
            val openingDay = if (schedule.crossesMidnight) {
                previousIsoDay(isoDayNumber(candidate.dayOfWeek))
            } else {
                isoDayNumber(candidate.dayOfWeek)
            }
            if (openingDay in schedule.days) return candidate
            candidate = candidate.plusDays(1)
        }
        return candidate
    }

    /** Human summary for the settings row, e.g. "22:00 – 07:00, weekdays". */
    fun describe(quietHours: QuietHours): String {
        val schedule = quietHours.sanitized()
        if (!schedule.enabled) return "Off"
        // An empty day set is a real state the settings screen can produce, and
        // saying "22:00 – 07:00, 0 days" would be nonsense. Say what it means.
        if (schedule.days.isEmpty()) return "Off — no days selected"
        val window = "${formatMinute(schedule.startMinuteOfDay)} – ${formatMinute(schedule.endMinuteOfDay)}"
        val dayLabel = when (schedule.days) {
            QuietHours.ALL_DAYS -> "every day"
            QuietHours.WEEKDAYS -> "weekdays"
            QuietHours.WEEKEND -> "weekends"
            else -> "${schedule.days.size} days"
        }
        return "$window, $dayLabel"
    }

    fun formatMinute(minuteOfDay: Int): String {
        val safe = minuteOfDay.coerceIn(0, QuietHours.MINUTES_PER_DAY - 1)
        return "%02d:%02d".format(safe / 60, safe % 60)
    }

    private fun isoDayNumber(day: DayOfWeek): Int = day.value

    private fun previousIsoDay(day: Int): Int = if (day <= 1) 7 else day - 1
}
