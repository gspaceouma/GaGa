package app.gagachat.core.common.diagnostics

import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log

/**
 * Detects a blocked UI thread — the condition Android turns into an ANR.
 *
 * Why this exists: when an ANR happens the system shows "GaGa isn't responding"
 * and, in the worst case, kills the process with no stack trace we can read. The
 * default uncaught-exception handler never runs for an ANR, so [CrashReporter]
 * cannot see it. This watchdog fills that gap.
 *
 * How it works: a daemon thread posts an empty [Runnable] to the main looper and
 * then sleeps for [timeoutMs]. If the runnable has not run by the time the
 * thread wakes up, the main thread is blocked. At that point we snapshot the main
 * thread's stack — which shows exactly which call is stuck — and hand it to
 * [onStall]. We then wait for the looper to drain before arming the next check,
 * so a single long stall produces exactly one report instead of a flood.
 *
 * Cost when healthy: one `Handler.post` plus one thread wake-up per
 * [timeoutMs] (5 s by default). That is negligible, and the thread sleeps for
 * the entire interval rather than spinning.
 *
 * @param timeoutMs how long the main thread may be blocked before we report.
 *   The platform ANR threshold is 5 s for input dispatch, so 5 s is the right
 *   default: we want to hear about it at the same moment the user does.
 */
class AnrWatchdog(
    private val timeoutMs: Long = DEFAULT_TIMEOUT_MS,
    private val onStall: (durationMs: Long, stack: String) -> Unit,
) {

    private val mainHandler = Handler(Looper.getMainLooper())

    @Volatile
    private var running = false

    @Volatile
    private var responded = true

    private var thread: Thread? = null

    private val ping = Runnable { responded = true }

    /** Starts watching. Idempotent. */
    @Synchronized
    fun start() {
        if (running) return
        running = true
        responded = true
        thread = Thread({ loop() }, "gaga-anr-watchdog").apply {
            isDaemon = true
            priority = Thread.MIN_PRIORITY
            start()
        }
        Log.i(TAG, "ANR watchdog started (timeout=${timeoutMs}ms)")
    }

    /** Stops watching and releases the thread. */
    @Synchronized
    fun stop() {
        running = false
        thread?.interrupt()
        thread = null
    }

    private fun loop() {
        while (running) {
            responded = false
            mainHandler.post(ping)
            val armedAt = SystemClock.uptimeMillis()
            try {
                Thread.sleep(timeoutMs)
            } catch (_: InterruptedException) {
                return
            }
            if (!running) return
            if (responded) continue

            // The main thread is still blocked. Capture where.
            val blockedMs = SystemClock.uptimeMillis() - armedAt
            val stack = runCatching {
                Looper.getMainLooper().thread.stackTrace.joinToString("\n") { "    at $it" }
            }.getOrDefault("    <stack unavailable>")

            runCatching { onStall(blockedMs, stack) }
                .onFailure { Log.w(TAG, "ANR handler failed", it) }

            // Wait for the looper to recover before arming the next check so one
            // long freeze yields one report, not one per timeout window.
            while (running && !responded) {
                try {
                    Thread.sleep(RECOVERY_POLL_MS)
                } catch (_: InterruptedException) {
                    return
                }
            }
        }
    }

    companion object {
        private const val TAG = "GaGaAnrWatchdog"

        /** Matches the platform's input-dispatch ANR threshold. */
        const val DEFAULT_TIMEOUT_MS = 5_000L

        private const val RECOVERY_POLL_MS = 250L
    }
}
