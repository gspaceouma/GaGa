package app.gagachat.core.data.security

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLockPolicyTest {

    @Test
    fun `unknown background time locks`() {
        assertTrue(AppLockPolicy.shouldLock(null, 10_000L, AppLockTimeout.FIVE_MINUTES))
    }

    @Test
    fun `immediately locks as soon as the app is backgrounded`() {
        assertTrue(AppLockPolicy.shouldLock(1_000L, 1_000L, AppLockTimeout.IMMEDIATELY))
        assertTrue(AppLockPolicy.shouldLock(1_000L, 1_001L, AppLockTimeout.IMMEDIATELY))
    }

    @Test
    fun `within grace period stays unlocked`() {
        assertFalse(AppLockPolicy.shouldLock(1_000L, 20_000L, AppLockTimeout.THIRTY_SECONDS))
        assertFalse(AppLockPolicy.shouldLock(1_000L, 50_000L, AppLockTimeout.ONE_MINUTE))
        assertFalse(AppLockPolicy.shouldLock(1_000L, 200_000L, AppLockTimeout.FIVE_MINUTES))
    }

    @Test
    fun `at and beyond the timeout locks`() {
        assertTrue(AppLockPolicy.shouldLock(0L, 30_000L, AppLockTimeout.THIRTY_SECONDS))
        assertTrue(AppLockPolicy.shouldLock(0L, 30_001L, AppLockTimeout.THIRTY_SECONDS))
        assertTrue(AppLockPolicy.shouldLock(0L, 300_000L, AppLockTimeout.FIVE_MINUTES))
    }

    @Test
    fun `clock rollback fails closed`() {
        // elapsedRealtime restarted after a reboot, so the stored reference is
        // larger than "now". We must lock rather than grant a grace period.
        assertTrue(AppLockPolicy.shouldLock(900_000L, 5_000L, AppLockTimeout.FIVE_MINUTES))
    }

    @Test
    fun `unknown persisted name falls back to the strict default`() {
        assertTrue(AppLockTimeout.fromName("SOMETHING_NEW") == AppLockTimeout.IMMEDIATELY)
        assertTrue(AppLockTimeout.fromName(null) == AppLockTimeout.IMMEDIATELY)
        assertTrue(AppLockTimeout.fromName("FIVE_MINUTES") == AppLockTimeout.FIVE_MINUTES)
    }
}
