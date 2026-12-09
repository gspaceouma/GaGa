package app.gagachat.core.model

import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import org.junit.Assert.*
import org.junit.Test

class QuietHoursPolicyTest {

    private val zone = ZoneId.of("Asia/Dhaka")

    private fun at(text: String): ZonedDateTime =
        ZonedDateTime.of(java.time.LocalDateTime.parse(text), zone)

    private val overnight = QuietHours(
        enabled = true,
        startMinuteOfDay = 22 * 60,
        endMinuteOfDay = 7 * 60,
        days = QuietHours.ALL_DAYS,
    )

    @Test
    fun overnightWindowCoversLateEveningAndEarlyMorning() {
        // 2026-10-14 is a Wednesday.
        assertTrue(QuietHoursPolicy.isWithinWindow(overnight, at("2026-10-14T22:00:00")))
        assertTrue(QuietHoursPolicy.isWithinWindow(overnight, at("2026-10-14T23:59:00")))
        assertTrue(QuietHoursPolicy.isWithinWindow(overnight, at("2026-10-15T00:00:00")))
        assertTrue(QuietHoursPolicy.isWithinWindow(overnight, at("2026-10-15T06:59:00")))
        assertFalse(QuietHoursPolicy.isWithinWindow(overnight, at("2026-10-15T07:00:00")))
        assertFalse(QuietHoursPolicy.isWithinWindow(overnight, at("2026-10-14T21:59:00")))
        assertFalse(QuietHoursPolicy.isWithinWindow(overnight, at("2026-10-14T12:00:00")))
    }

    @Test
    fun sameDayWindowIsHalfOpen() {
        val lunch = QuietHours(enabled = true, startMinuteOfDay = 12 * 60, endMinuteOfDay = 13 * 60)
        assertTrue(QuietHoursPolicy.isWithinWindow(lunch, at("2026-10-14T12:00:00")))
        assertTrue(QuietHoursPolicy.isWithinWindow(lunch, at("2026-10-14T12:59:00")))
        assertFalse(QuietHoursPolicy.isWithinWindow(lunch, at("2026-10-14T13:00:00")))
        assertFalse(QuietHoursPolicy.isWithinWindow(lunch, at("2026-10-14T11:59:00")))
    }

    @Test
    fun dayMaskUsesTheDayTheWindowOpens() {
        // Friday only, 22:00 -> 07:00. 2026-10-16 is a Friday.
        val fridayNight = overnight.copy(days = setOf(5))
        assertTrue(QuietHoursPolicy.isWithinWindow(fridayNight, at("2026-10-16T23:00:00")))
        // Saturday 03:00 belongs to the window that opened Friday night.
        assertTrue(QuietHoursPolicy.isWithinWindow(fridayNight, at("2026-10-17T03:00:00")))
        // Saturday 23:00 is a new evening and not covered.
        assertFalse(QuietHoursPolicy.isWithinWindow(fridayNight, at("2026-10-17T23:00:00")))
        // Thursday 23:00 is not covered.
        assertFalse(QuietHoursPolicy.isWithinWindow(fridayNight, at("2026-10-15T23:00:00")))
    }

    @Test
    fun disabledOrDegenerateWindowNeverSuppresses() {
        assertFalse(QuietHoursPolicy.isWithinWindow(overnight.copy(enabled = false), at("2026-10-14T23:00:00")))
        assertFalse(QuietHoursPolicy.isWithinWindow(overnight.copy(startMinuteOfDay = 600, endMinuteOfDay = 600), at("2026-10-14T10:00:00")))
        assertFalse(QuietHoursPolicy.isWithinWindow(overnight.copy(days = emptySet()), at("2026-10-14T23:00:00")))
    }

    @Test
    fun favouritesBypassOnlyWhenAllowed() {
        val quietNow = at("2026-10-14T23:00:00")
        assertFalse(QuietHoursPolicy.suppressesMessage(overnight, quietNow, isFavorite = true))
        assertTrue(QuietHoursPolicy.suppressesMessage(overnight, quietNow, isFavorite = false))
        val strict = overnight.copy(allowFavorites = false)
        assertTrue(QuietHoursPolicy.suppressesMessage(strict, quietNow, isFavorite = true))
    }

    @Test
    fun callsStillRingByDefaultAndCanBeSilenced() {
        val quietNow = at("2026-10-14T23:00:00")
        assertFalse(QuietHoursPolicy.suppressesCall(overnight, quietNow, isFavorite = false))
        val silentCalls = overnight.copy(callsStillRing = false)
        assertTrue(QuietHoursPolicy.suppressesCall(silentCalls, quietNow, isFavorite = false))
        assertFalse(QuietHoursPolicy.suppressesCall(silentCalls, quietNow, isFavorite = true))
    }

    @Test
    fun nextEndHandlesOvernightAndSkipsUnselectedDays() {
        val end = QuietHoursPolicy.nextEnd(overnight, at("2026-10-14T23:00:00"))
        assertEquals(at("2026-10-15T07:00:00"), end)

        // Already past the end: the next close is tomorrow morning.
        val nextDay = QuietHoursPolicy.nextEnd(overnight, at("2026-10-15T08:00:00"))
        assertEquals(at("2026-10-16T07:00:00"), nextDay)

        // Friday-only window queried on a Wednesday closes on the next Saturday.
        val fridayOnly = overnight.copy(days = setOf(5))
        assertEquals(at("2026-10-17T07:00:00"), QuietHoursPolicy.nextEnd(fridayOnly, at("2026-10-14T23:00:00")))

        assertNull(QuietHoursPolicy.nextEnd(overnight.copy(enabled = false), at("2026-10-14T23:00:00")))
    }

    @Test
    fun durationAndSummaryAreHumanReadable() {
        assertEquals(9 * 60, overnight.durationMinutes)
        assertEquals("22:00 – 07:00, every day", QuietHoursPolicy.describe(overnight))
        assertEquals("22:00 – 07:00, weekdays", QuietHoursPolicy.describe(overnight.copy(days = QuietHours.WEEKDAYS)))
        assertEquals("Off", QuietHoursPolicy.describe(overnight.copy(enabled = false)))
        assertEquals("07:05", QuietHoursPolicy.formatMinute(7 * 60 + 5))
    }

    @Test
    fun sanitizedClampsHandEditedValues() {
        val broken = QuietHours(enabled = true, startMinuteOfDay = -5, endMinuteOfDay = 5000, days = setOf(0, 9))
        val fixed = broken.sanitized()
        assertEquals(0, fixed.startMinuteOfDay)
        assertEquals(QuietHours.MINUTES_PER_DAY - 1, fixed.endMinuteOfDay)
        assertEquals(QuietHours.ALL_DAYS, fixed.days)
    }

    @Test
    fun fromTimesBuildsTheSameWindow() {
        val built = QuietHours.fromTimes(LocalTime.of(22, 30), LocalTime.of(6, 15))
        assertEquals(22 * 60 + 30, built.startMinuteOfDay)
        assertEquals(6 * 60 + 15, built.endMinuteOfDay)
        assertTrue(built.crossesMidnight)
    }
}
