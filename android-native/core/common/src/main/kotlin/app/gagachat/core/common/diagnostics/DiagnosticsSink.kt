package app.gagachat.core.common.diagnostics

/**
 * Destination for non-fatal diagnostics (crash monitoring, ANR reports,
 * background-worker failures).
 *
 * `core:common` deliberately knows nothing about Firebase, so the concrete
 * implementation lives in the `:app` module and is installed once from
 * `GagaApplication.onCreate()`. Every call site is therefore safe to use from
 * any module — including workers and services that run with no Activity — and
 * degrades to a no-op when no sink has been installed (unit tests, benchmark
 * builds, or a build without `google-services.json`).
 *
 * Implementations MUST NOT throw. Reporting a failure must never itself become
 * a failure, so the contract is: swallow everything.
 */
interface DiagnosticsSink {

    /**
     * Records a handled (non-fatal) failure.
     *
     * @param throwable the failure, or `null` when only a message is available.
     * @param scope short, stable identifier of the subsystem, e.g.
     *   `"worker:MessageSendWorker"`, `"service:ActiveCallService"`, `"anr"`.
     * @param attributes extra key/value breadcrumbs attached to the report.
     */
    fun recordNonFatal(
        throwable: Throwable?,
        scope: String,
        attributes: Map<String, String> = emptyMap(),
    )

    /** Records a breadcrumb that will accompany any later report. */
    fun log(scope: String, message: String)
}
