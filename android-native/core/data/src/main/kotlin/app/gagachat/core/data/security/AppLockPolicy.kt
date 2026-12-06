package app.gagachat.core.data.security

/**
 * How long GaGa may stay in the background before App Lock re-arms.
 *
 * The default is [IMMEDIATELY] because that is what the previous build did
 * unconditionally: leaving the app always required the device credential on
 * return. Adding a grace period is opt-in, so no existing user silently gets a
 * weaker lock after updating.
 */
enum class AppLockTimeout(val millis: Long) {
    IMMEDIATELY(0L),
    THIRTY_SECONDS(30_000L),
    ONE_MINUTE(60_000L),
    FIVE_MINUTES(300_000L),
    ;

    companion object {
        fun fromName(name: String?): AppLockTimeout =
            entries.firstOrNull { it.name == name } ?: IMMEDIATELY
    }
}

/**
 * Pure decision logic for App Lock, kept free of Android types so it can be
 * unit-tested on the JVM.
 *
 * Timing uses `SystemClock.elapsedRealtime()` (monotonic, counts including deep
 * sleep) rather than wall-clock time. Wall clock is user- and network-settable,
 * so a user could otherwise defeat the lock by moving the device clock
 * backwards. `elapsedRealtime` resets to zero on reboot, which is exactly the
 * case the negative-delta branch handles: a stored reference from a previous
 * boot is meaningless, so we fail closed and lock.
 */
object AppLockPolicy {
    /**
     * @param lastBackgroundedAt elapsedRealtime at the moment the app went to
     *   the background, or null if unknown (cold start, process death).
     * @param now elapsedRealtime now.
     * @return true when the credential must be requested again.
     */
    fun shouldLock(
        lastBackgroundedAt: Long?,
        now: Long,
        timeout: AppLockTimeout,
    ): Boolean {
        if (lastBackgroundedAt == null) return true
        val elapsed = now - lastBackgroundedAt
        // Negative means the monotonic clock restarted (reboot) or the stored
        // value is corrupt. Either way the grace period cannot be trusted.
        if (elapsed < 0L) return true
        return elapsed >= timeout.millis
    }
}
