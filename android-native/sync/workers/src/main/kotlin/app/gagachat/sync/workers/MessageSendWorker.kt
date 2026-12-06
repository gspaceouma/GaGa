package app.gagachat.sync.workers

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.gagachat.core.common.Constants
import app.gagachat.core.common.diagnostics.BackgroundFailureMonitor
import app.gagachat.core.common.result.AppResult
import app.gagachat.core.data.repository.MessageRepository
import app.gagachat.sync.outbox.OutboxWork
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Retries a single pending text message (PDF §4 — idempotent send). The stable
 * `clientMessageId` is the idempotency key, so retries can never duplicate a
 * message on the server.
 */
@HiltWorker
class MessageSendWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val messageRepository: MessageRepository,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val clientMessageId = inputData.getString(OutboxWork.KEY_CLIENT_MESSAGE_ID)
            ?: return Result.failure()

        return when (messageRepository.retry(clientMessageId)) {
            is AppResult.Success -> Result.success()
            is AppResult.Failure ->
                if (runAttemptCount < Constants.OUTBOX_MAX_ATTEMPTS) {
                    Result.retry()
                } else {
                    // Out of retries: surface a terminal FAILED state so the UI can
                    // offer a manual retry instead of a message stuck on PENDING.
                    messageRepository.markFailed(clientMessageId)
                    Result.failure()
                }
            // "Not ready yet" (e.g. the attachment is still uploading) must not
            // consume the retry budget that exists for *send* failures. Once the
            // attempts run out we simply stop: the media pipeline owns the row
            // and re-enqueues this worker after a successful upload.
            AppResult.Loading ->
                if (runAttemptCount < Constants.OUTBOX_MAX_ATTEMPTS) Result.retry() else Result.success()
        }
    }
}
