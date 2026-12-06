package app.gagachat.core.common.diagnostics

import android.util.Log
import java.text.SimpleDateFormat
import java.util.ArrayDeque
import java.util.Date
import java.util.Locale

/**
 * Central record of failures that happen while no screen is on top: background
 * workers, foreground services and call sessions.
 *
 * These are the hardest failures to notice — the user sees "my message never
 * sent" or "the call dropped" rather than a crash dialog — so every one of them
 * is (a) written to logcat under a single tag for `adb logcat` triage, (b) kept
 * in a small in-memory ring buffer that the in-app diagnostics screen can show,
 * and (c) forwarded to the installed [DiagnosticsSink] (Crashlytics in release).
 *
 * Thread-safe and dependency-free; safe to call from any worker thread.
 */
object BackgroundFailureMonitor {

    private const val TAG = "GaGaBgFailure"
    private const val MAX_ENTRIES = 64

    private val entries = ArrayDeque<String>(MAX_ENTRIES)
    private val lock = Any()

    @Volatile
    private var sink: DiagnosticsSink? = null

    private val timeFormat = SimpleDateFormat("HH:mm:ss.SSS", Locale.US)

    /** Installs the reporting backend. Safe to call more than once. */
    fun install(sink: DiagnosticsSink) {
        this.sink = sink
    }

    /** A WorkManager job exhausted its retries (or failed outright). */
    fun recordWorkerFailure(
        worker: String,
        attempt: Int,
        throwable: Throwable? = null,
        detail: String? = null,
    ) {
        val scope = "worker:$worker"
        val attributes = buildMap {
            put("worker", worker)
            put("run_attempt", attempt.toString())
            if (detail != null) put("detail", detail)
        }
        emit(scope, "worker failed (attempt=$attempt${detail?.let { ", $it" } ?: ""})", throwable, attributes)
    }

    /** A foreground service failed to start, stopped unexpectedly or threw. */
    fun recordServiceFailure(
        service: String,
        throwable: Throwable? = null,
        detail: String? = null,
    ) {
        val scope = "service:$service"
        val attributes = buildMap {
            put("service", service)
            if (detail != null) put("detail", detail)
        }
        emit(scope, "service failure${detail?.let { ": $it" } ?: ""}", throwable, attributes)
    }

    /**
     * A call stage failed. [stage] is one of `connect`, `publish`, `reconnect`,
     * `disconnect` — enough to tell a signalling problem from a media problem.
     */
    fun recordCallFailure(
        stage: String,
        throwable: Throwable? = null,
        detail: String? = null,
    ) {
        val scope = "call:$stage"
        val attributes = buildMap {
            put("call_stage", stage)
            if (detail != null) put("detail", detail)
        }
        emit(scope, "call failure at $stage${detail?.let { ": $it" } ?: ""}", throwable, attributes)
    }

    /**
     * Connectivity came back while a call was live. Recorded as a breadcrumb
     * (not a failure) so a later "call dropped" report shows whether the network
     * actually recovered before the disconnect.
     */
    fun recordNetworkRecovery(detail: String) {
        emit("call:network", "connectivity restored ($detail)", null, mapOf("detail" to detail))
    }

    /** Connectivity was lost while a call was live. */
    fun recordNetworkLoss(detail: String) {
        emit("call:network", "connectivity lost ($detail)", null, mapOf("detail" to detail))
    }

    /** The UI thread stopped responding for longer than the ANR threshold. */
    fun recordAnr(durationMs: Long, stack: String) {
        emit(
            scope = "anr",
            message = "main thread blocked for ${durationMs}ms",
            throwable = null,
            attributes = mapOf("blocked_ms" to durationMs.toString()),
            extra = stack,
        )
    }

    /** Snapshot of recent failures, newest first, for the diagnostics screen. */
    fun recent(): List<String> = synchronized(lock) { entries.toList() }

    /** Clears the ring buffer (used by the diagnostics screen's "clear" action). */
    fun clear() = synchronized(lock) { entries.clear() }

    private fun emit(
        scope: String,
        message: String,
        throwable: Throwable?,
        attributes: Map<String, String>,
        extra: String? = null,
    ) {
        val line = buildString {
            append(timeFormat.format(Date()))
            append(' ')
            append(scope)
            append(" — ")
            append(message)
            if (extra != null) {
                append('\n')
                append(extra)
            }
        }
        Log.w(TAG, line, throwable)
        synchronized(lock) {
            if (entries.size >= MAX_ENTRIES) entries.removeLast()
            entries.addFirst(line)
        }
        val target = sink ?: return
        runCatching { target.recordNonFatal(throwable, scope, attributes) }
        runCatching { target.log(scope, message) }
    }
}
