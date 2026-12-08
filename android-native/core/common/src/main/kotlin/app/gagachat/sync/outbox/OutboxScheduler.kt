package app.gagachat.sync.outbox

/**
 * WorkManager unique names and input keys shared by the scheduler and workers.
 */
object OutboxWork {
    const val MESSAGE_SEND = "gaga_message_send"
    const val MEDIA_UPLOAD = "gaga_media_upload"
    const val CONVERSATION_SYNC = "gaga_conversation_sync"
    const val MESSAGE_SYNC = "gaga_message_sync"
    const val PERIODIC_SYNC = "gaga_periodic_sync"
    const val SCHEDULED_SEND = "gaga_scheduled_send"

    /**
     * User-triggered sync from Settings. Deliberately a *separate* unique name
     * from [PERIODIC_SYNC]: the periodic job uses `KEEP`, so re-enqueueing under
     * that name while a run was pending would be a no-op and the "Retry" button
     * would appear to do nothing.
     */
    const val MANUAL_SYNC = "gaga_manual_sync"

    const val KEY_CLIENT_MESSAGE_ID = "client_message_id"
    const val KEY_CONVERSATION_ID = "conversation_id"
}

/**
 * Durable outbox scheduler contract (PDF §4, §6, §13). Every send/upload/sync is
 * a WorkManager request with network constraints and exponential backoff, so work
 * survives process death and retries safely. Idempotency is guaranteed upstream
 * by the stable `clientMessageId`.
 *
 * The interface lives in `:core:common` (which every layer depends on) so the
 * data layer can enqueue durable work without depending on `:sync:workers`
 * (which would be a circular dependency). The implementation lives in
 * `:sync:workers` because it references the concrete worker classes.
 */
interface OutboxScheduler {
    fun enqueueMessageSend(clientMessageId: String)
    fun enqueueMediaUpload()
    fun enqueueConversationSync()
    fun enqueueMessageSync(conversationId: String)
    fun schedulePeriodicSync()

    /**
     * Runs the full safety-net sync immediately, on demand.
     *
     * Backs the "Retry synchronization" action in Settings > Multi-Device & Sync.
     * Unlike [schedulePeriodicSync] this is a one-shot job that *replaces* any
     * pending manual run, so tapping the row always produces a fresh attempt.
     */
    fun retrySync()

    /**
     * Queues a durable one-shot job that delivers a previously scheduled message
     * once [delayMillis] elapses (used by the "send later" feature).
     */
    fun enqueueScheduledMessage(clientMessageId: String, delayMillis: Long)

    /** Cancels a pending scheduled-send job (the user un-scheduled the message). */
    fun cancelScheduledMessage(clientMessageId: String)
}
