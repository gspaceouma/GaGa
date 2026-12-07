package app.gagachat.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GroupEventTest {

    private val base = GroupEvent(
        id = "event-1",
        groupId = "group-1",
        createdBy = "owner",
        title = "Team dinner",
        startsAt = 1_000L,
        endsAt = 2_000L,
        rsvps = mapOf(
            "alice" to EventRsvp.GOING,
            "bob" to EventRsvp.GOING,
            "carol" to EventRsvp.MAYBE,
            "dave" to EventRsvp.DECLINED,
        ),
    )

    @Test
    fun `upcoming only before the start`() {
        assertTrue(base.isUpcoming(999L))
        assertFalse(base.isUpcoming(1_000L))
        assertFalse(base.isUpcoming(1_500L))
    }

    @Test
    fun `happening is inclusive of both edges`() {
        assertFalse(base.isHappening(999L))
        assertTrue(base.isHappening(1_000L))
        assertTrue(base.isHappening(1_500L))
        assertTrue(base.isHappening(2_000L))
        assertFalse(base.isHappening(2_001L))
    }

    @Test
    fun `event without an end never counts as happening`() {
        val openEnded = base.copy(endsAt = null)
        assertFalse(openEnded.isHappening(1_500L))
    }

    @Test
    fun `counts group each rsvp separately`() {
        assertEquals(2, base.count(EventRsvp.GOING))
        assertEquals(1, base.count(EventRsvp.MAYBE))
        assertEquals(1, base.count(EventRsvp.DECLINED))
    }

    @Test
    fun `missing rsvp is null rather than declined`() {
        assertNull(base.rsvpFor("erin"))
        assertEquals(EventRsvp.GOING, base.rsvpFor("alice"))
    }

    @Test
    fun `time label joins start and end when both exist`() {
        val label = base.timeLabel { millis -> "t$millis" }
        assertEquals("t1000 \u2013 t2000", label)
    }

    @Test
    fun `time label shows only the start for open ended events`() {
        val label = base.copy(endsAt = null).timeLabel { millis -> "t$millis" }
        assertEquals("t1000", label)
    }

    @Test
    fun `wire values map case insensitively and reject unknown`() {
        assertEquals(EventRsvp.GOING, EventRsvp.fromWire("GOING"))
        assertEquals(EventRsvp.MAYBE, EventRsvp.fromWire("maybe"))
        assertEquals(EventRsvp.DECLINED, EventRsvp.fromWire("Declined"))
        assertNull(EventRsvp.fromWire("tentative"))
        assertNull(EventRsvp.fromWire(null))
    }
}
