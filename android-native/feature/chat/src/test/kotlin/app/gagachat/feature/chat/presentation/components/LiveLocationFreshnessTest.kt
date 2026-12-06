package app.gagachat.feature.chat.presentation.components

import org.junit.Assert.assertEquals
import org.junit.Test

class LiveLocationFreshnessTest {
    private val now = 1_800_000_000_000L
    private val expiry = now + 10 * 60_000L

    @Test
    fun freshCoordinateUpdateIsLive() {
        assertEquals(
            LiveLocationFreshness.FRESH,
            liveLocationFreshness(now - 30_000L, now, expiry),
        )
    }

    @Test
    fun missingFirstUpdateShowsWaiting() {
        assertEquals(
            LiveLocationFreshness.WAITING,
            liveLocationFreshness(null, now, expiry),
        )
    }

    @Test
    fun oldCoordinateUpdateIsMarkedStale() {
        assertEquals(
            LiveLocationFreshness.STALE,
            liveLocationFreshness(now - 151_000L, now, expiry),
        )
    }

    @Test
    fun expiryTakesPrecedenceOverFreshCoordinate() {
        assertEquals(
            LiveLocationFreshness.ENDED,
            liveLocationFreshness(now, expiry, expiry),
        )
    }

    @Test
    fun futureTimestampIsNotTreatedAsFresh() {
        assertEquals(
            LiveLocationFreshness.STALE,
            liveLocationFreshness(now + 60_000L, now, expiry),
        )
    }
}
