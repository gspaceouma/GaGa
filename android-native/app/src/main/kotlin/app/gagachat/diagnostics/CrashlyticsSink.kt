package app.gagachat.diagnostics

import android.util.Log
import app.gagachat.core.common.diagnostics.DiagnosticsSink
import com.google.firebase.crashlytics.FirebaseCrashlytics

/**
 * [DiagnosticsSink] backed by Firebase Crashlytics.
 *
 * Every call is defensive. `FirebaseCrashlytics.getInstance()` throws
 * `IllegalStateException` when Firebase was never initialised — which is the
 * normal case for a debug build without `google-services.json`, for benchmark
 * builds and for unit tests. Reporting must never be the reason the app fails,
 * so a missing backend silently degrades to "logcat only" (which
 * [app.gagachat.core.common.diagnostics.BackgroundFailureMonitor] already does
 * before it ever reaches this class).
 *
 * Crashlytics groups non-fatals by stack trace. ANRs and worker failures often
 * have no stack trace at all, so each report also sets `scope` as a custom key
 * and logs the message — that is what makes "which worker failed" answerable in
 * the console instead of a wall of identical `Non-fatal` rows.
 */
class CrashlyticsSink : DiagnosticsSink {

    private val crashlytics: FirebaseCrashlytics? by lazy {
        runCatching { FirebaseCrashlytics.getInstance() }
            .onFailure { Log.i(TAG, "Crashlytics unavailable; diagnostics stay local", it) }
            .getOrNull()
    }

    /** Enables collection. Called once from `GagaApplication.onCreate()`. */
    fun enable() {
        runCatching { crashlytics?.setCrashlyticsCollectionEnabled(true) }
            .onFailure { Log.w(TAG, "Could not enable Crashlytics collection", it) }
    }

    override fun recordNonFatal(
        throwable: Throwable?,
        scope: String,
        attributes: Map<String, String>,
    ) {
        val target = crashlytics ?: return
        runCatching {
            target.setCustomKey(KEY_SCOPE, scope)
            attributes.forEach { (key, value) -> target.setCustomKey(key, value) }
            if (throwable != null) {
                target.recordException(throwable)
            } else {
                // No throwable: record a synthetic one so the event is still
                // visible and grouped by scope rather than being a bare log line.
                target.recordException(ScopedDiagnosticException(scope, attributes))
            }
        }.onFailure { Log.w(TAG, "Crashlytics recordNonFatal failed", it) }
    }

    override fun log(scope: String, message: String) {
        val target = crashlytics ?: return
        runCatching { target.log("[$scope] $message") }
    }

    /**
     * A stackless report needs *some* throwable for Crashlytics to group on.
     * The message carries the scope and attributes so the console row is
     * self-describing.
     */
    private class ScopedDiagnosticException(
        scope: String,
        attributes: Map<String, String>,
    ) : Exception(
        buildString {
            append("GaGa diagnostic: ")
            append(scope)
            if (attributes.isNotEmpty()) {
                append(" { ")
                append(attributes.entries.joinToString(", ") { "${it.key}=${it.value}" })
                append(" }")
            }
        },
    )

    private companion object {
        const val TAG = "GaGaCrashlytics"
        const val KEY_SCOPE = "gaga_scope"
    }
}
