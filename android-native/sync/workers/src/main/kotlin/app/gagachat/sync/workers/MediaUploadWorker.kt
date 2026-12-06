package app.gagachat.sync.workers

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import app.gagachat.core.common.diagnostics.BackgroundFailureMonitor
import app.gagachat.core.data.repository.MediaRepository
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject

/**
 * Drains the durable media upload queue (PDF §6). Safe to run repeatedly: each
 * upload row carries its own state and progress, so a killed process resumes
 * where it left off.
 */
@HiltWorker
class MediaUploadWorker @AssistedInject constructor(
    @Assisted appContext: Context,
    @Assisted params: WorkerParameters,
    private val mediaRepository: MediaRepository,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        return runCatching {
            mediaRepository.processQueue()
            Result.success()
        }.getOrElse {
            if (it is kotlinx.coroutines.CancellationException) throw it
            // WorkManager must keep trying after long Wi-Fi-only deferrals;
            // the repository marks exhausted per-file failures terminal.
            BackgroundFailureMonitor.recordWorkerFailure(
                worker = WORKER_NAME,
                attempt = runAttemptCount,
                throwable = it,
                detail = "media queue drain failed",
            )
            Result.retry()
        }
    }

    private companion object {
        const val WORKER_NAME = "MediaUploadWorker"
    }
}
