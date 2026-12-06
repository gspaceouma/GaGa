package app.gagachat.feature.chat.location

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveLocationFixPolicyTest {
    private val now = 1_800_000_000_000L

    @Test
    fun acceptsFreshDhakaFixWithUsableAccuracy() {
        assertTrue(
            isLiveLocationFixUsable(
                latitude = 23.8759,
                longitude = 90.3795,
                timestampMillis = now - 8_000L,
                nowMillis = now,
                accuracyMeters = 18f,
            ),
        )
    }

    @Test
    fun rejectsStaleCachedFix() {
        assertFalse(
            isLiveLocationFixUsable(23.8759, 90.3795, now - 121_000L, now, 20f),
        )
    }

    @Test
    fun rejectsOutOfRangeCoordinates() {
        assertFalse(isLiveLocationFixUsable(91.0, 90.0, now, now, 10f))
        assertFalse(isLiveLocationFixUsable(23.0, 181.0, now, now, 10f))
    }

    @Test
    fun rejectsPoorOrInvalidAccuracy() {
        assertFalse(isLiveLocationFixUsable(23.8759, 90.3795, now, now, 201f))
        assertFalse(isLiveLocationFixUsable(23.8759, 90.3795, now, now, Float.NaN))
    }

    @Test
    fun rejectsZeroTimestampAndUnreasonablyFutureFix() {
        assertFalse(isLiveLocationFixUsable(23.8759, 90.3795, 0L, now, 10f))
        assertFalse(isLiveLocationFixUsable(23.8759, 90.3795, now + 31_000L, now, 10f))
    }
}
