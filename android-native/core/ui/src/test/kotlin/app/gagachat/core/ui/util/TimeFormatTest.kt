package app.gagachat.core.ui.util

import java.util.Locale
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * `TimeFormat` renders every chat bubble, conversation row and call-history
 * entry, so a formatting regression is visible to every user on every screen.
 * It had no coverage at all before this test.
 *
 * The default locale is pinned because the formatters are built from
 * `Locale.getDefault()`; without pinning, the expected strings would depend on
 * the machine running the build.
 */
class TimeFormatTest {

    private lateinit var previous: Locale

    @Before fun pinLocale() {
        previous = Locale.getDefault()
        Locale.setDefault(Locale.US)
    }

    @After fun restoreLocale() {
        Locale.setDefault(previous)
    }

    @Test fun messageTimeUsesTwelveHourClock() {
        // 2025-10-09T08:53:20Z -> "8:53 AM" in US locale.
        val epoch = 1_760_000_000_000L
        val formatted = TimeFormat.messageTime(epoch)
        assertTrue("expected a 12-hour label, got '$formatted'", formatted.contains("AM") || formatted.contains("PM"))
        assertTrue("expected a colon between hour and minute, got '$formatted'", formatted.contains(":"))
    }

    @Test fun callDurationIsAlwaysMinutesAndSeconds() {
        assertEquals("00:00", TimeFormat.callDuration(0L))
        assertEquals("00:09", TimeFormat.callDuration(TimeUnit.SECONDS.toMillis(9)))
        assertEquals("01:05", TimeFormat.callDuration(TimeUnit.SECONDS.toMillis(65)))
        assertEquals("10:00", TimeFormat.callDuration(TimeUnit.MINUTES.toMillis(10)))
        assertEquals("61:01", TimeFormat.callDuration(TimeUnit.MINUTES.toMillis(61) + 1_000L))
    }

    @Test fun conversationTimeCollapsesVeryRecentMessages() {
        val now = System.currentTimeMillis()
        assertEquals("now", TimeFormat.conversationTime(now))
        assertEquals("now", TimeFormat.conversationTime(now - TimeUnit.SECONDS.toMillis(30)))
    }

    @Test fun conversationTimeReportsMinutesThenHours() {
        val now = System.currentTimeMillis()
        assertEquals("5m", TimeFormat.conversationTime(now - TimeUnit.MINUTES.toMillis(5)))
        // Anything under an hour is reported as minutes regardless of the date,
        // so this assertion is time-of-day independent.
        assertEquals("59m", TimeFormat.conversationTime(now - TimeUnit.MINUTES.toMillis(59)))
        // A three-hour-old message on the same calendar day shows the clock time
        // ("5:56 PM"); after midnight it reads "Yesterday".
        val threeHours = TimeFormat.conversationTime(now - TimeUnit.HOURS.toMillis(3))
        assertTrue("got '$threeHours'", threeHours.contains(":") || threeHours == "Yesterday")
    }

    @Test fun conversationTimeUsesYesterdayAndDatesForOlderMessages() {
        val now = System.currentTimeMillis()
        assertEquals("Yesterday", TimeFormat.conversationTime(now - TimeUnit.DAYS.toMillis(1)))
        val older = TimeFormat.conversationTime(now - TimeUnit.DAYS.toMillis(30))
        assertTrue("expected a date label, got '$older'", older.isNotBlank() && older != "Yesterday")
    }

    @Test fun daySeparatorNamesTodayAndYesterday() {
        val now = System.currentTimeMillis()
        assertEquals("Today", TimeFormat.daySeparator(now))
        assertEquals("Yesterday", TimeFormat.daySeparator(now - TimeUnit.DAYS.toMillis(1)))
        val older = TimeFormat.daySeparator(now - TimeUnit.DAYS.toMillis(400))
        assertTrue("expected a full date, got '$older'", older.contains(","))
    }

    @Test fun lastSeenScalesFromSecondsToDays() {
        val now = System.currentTimeMillis()
        assertEquals("last seen just now", TimeFormat.lastSeen(now))
        assertEquals("last seen 5m ago", TimeFormat.lastSeen(now - TimeUnit.MINUTES.toMillis(5)))
        assertEquals("last seen 3h ago", TimeFormat.lastSeen(now - TimeUnit.HOURS.toMillis(3)))
        assertEquals("last seen 4d ago", TimeFormat.lastSeen(now - TimeUnit.DAYS.toMillis(4)))
    }

    @Test fun callRelativeTimeScalesFromMinutesToDays() {
        val now = System.currentTimeMillis()
        assertEquals("just now", TimeFormat.callRelativeTime(now))
        assertEquals("5m ago", TimeFormat.callRelativeTime(now - TimeUnit.MINUTES.toMillis(5)))
        // Beyond yesterday the label is a calendar date ("Nov 30"), not a
        // relative count — that is the documented behaviour of call history.
        val fourDays = TimeFormat.callRelativeTime(now - TimeUnit.DAYS.toMillis(4))
        assertTrue("got '$fourDays'", fourDays.isNotBlank() && !fourDays.endsWith("ago") && fourDays != "Yesterday")
    }

    @Test fun formattingIsRepeatableAcrossManyCalls() {
        // Guards the ThreadLocal fast path: a leaked/cleared formatter must not
        // change the output of a later call on the same thread.
        val epoch = 1_760_000_000_000L
        val first = TimeFormat.messageTime(epoch)
        repeat(1_000) { TimeFormat.messageTime(epoch + it) }
        assertEquals(first, TimeFormat.messageTime(epoch))
    }
}
