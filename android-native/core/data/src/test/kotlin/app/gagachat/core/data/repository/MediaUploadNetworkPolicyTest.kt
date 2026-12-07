package app.gagachat.core.data.repository

import android.content.Context
import app.gagachat.core.common.di.DispatcherProvider
import app.gagachat.core.common.network.NetworkMonitor
import app.gagachat.core.common.util.IdGenerator
import app.gagachat.core.common.util.TimeProvider
import app.gagachat.core.data.media.MediaCompressor
import app.gagachat.core.data.preferences.SettingsCenterPreferences
import app.gagachat.core.database.dao.MessageDao
import app.gagachat.core.database.dao.UploadDao
import app.gagachat.core.network.storage.SupabaseStorageApi
import app.gagachat.sync.outbox.OutboxScheduler
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Test

/**
 * Data & Storage policy consumer (Master Spec §8 — "Upload media on Wi-Fi only"
 * and "Data saver"). When the user opted to avoid metered data and the active
 * network is metered, the durable upload queue must be left untouched; otherwise
 * the queue drains normally.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class MediaUploadNetworkPolicyTest {

    private fun dispatchers(d: CoroutineDispatcher) = object : DispatcherProvider {
        override val main = d
        override val io = d
        override val default = d
        override val computation = d
    }

    private fun repo(
        settingsCenter: SettingsCenterPreferences,
        networkMonitor: NetworkMonitor,
        uploadDao: UploadDao,
        scope: CoroutineScope,
        d: CoroutineDispatcher,
        messageDao: MessageDao = mockk(relaxed = true),
        messageRepository: MessageRepository = mockk(relaxed = true),
    ) = DefaultMediaRepository(
        context = mockk<Context>(relaxed = true),
        messageDao = messageDao,
        uploadDao = uploadDao,
        storageApi = mockk<SupabaseStorageApi>(relaxed = true),
        messageRepository = messageRepository,
        idGenerator = mockk<IdGenerator>(relaxed = true),
        timeProvider = mockk<TimeProvider>(relaxed = true),
        dispatchers = dispatchers(d),
        outboxScheduler = mockk<OutboxScheduler>(relaxed = true),
        compressor = mockk<MediaCompressor>(relaxed = true),
        settingsCenter = settingsCenter,
        networkMonitor = networkMonitor,
        applicationScope = scope,
    )

    @Test
    fun `metered wifi-only upload stays queued and asks WorkManager to retry`() = runTest {
        val d = UnconfinedTestDispatcher(testScheduler)
        val settingsCenter = mockk<SettingsCenterPreferences>()
        coEvery { settingsCenter.shouldDeferMediaUpload(any()) } returns true
        val networkMonitor = mockk<NetworkMonitor>()
        every { networkMonitor.isCurrentlyMetered() } returns true
        val uploadDao = mockk<UploadDao>(relaxed = true)
        coEvery { uploadDao.getQueued() } returns listOf(
            mockk<app.gagachat.core.database.entity.PendingUploadEntity>(relaxed = true),
        )

        val result = runCatching { repo(settingsCenter, networkMonitor, uploadDao, this, d).processQueue() }
        // The worker interprets this exception as a retry, not a successful
        // drain. Rows remain untouched and resume when Wi-Fi is permitted.
        org.junit.Assert.assertTrue(result.exceptionOrNull() is java.io.IOException)
        coVerify(exactly = 1) { uploadDao.getQueued() }
        coVerify(exactly = 0) { uploadDao.updateState(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `album with a terminally failed item never sends a partial album`() = runTest {
        val d = UnconfinedTestDispatcher(testScheduler)
        val settingsCenter = mockk<SettingsCenterPreferences>()
        coEvery { settingsCenter.shouldDeferMediaUpload(any()) } returns false
        val networkMonitor = mockk<NetworkMonitor>()
        every { networkMonitor.isCurrentlyMetered() } returns false
        val uploadDao = mockk<UploadDao>(relaxed = true)
        val messageDao = mockk<MessageDao>(relaxed = true)
        val messageRepository = mockk<MessageRepository>(relaxed = true)

        fun item(id: String, state: String, remoteUrl: String? = null) =
            app.gagachat.core.database.entity.PendingUploadEntity(
                uploadId = id,
                clientMessageId = "album-id",
                conversationId = "chat-id",
                localPath = "/unused/$id",
                mime = "image/jpeg",
                size = 100,
                type = "IMAGE",
                progress = if (remoteUrl == null) 0 else 100,
                attempts = if (state == "FAILED") 5 else 0,
                remoteUrl = remoteUrl,
                thumbnailUrl = null,
                state = state,
            )

        val first = item("a", "UPLOADED", "https://example.test/a")
        val second = item("b", "FAILED")
        val third = item("c", "QUEUED")
        // Only non-failed items appear in getQueued(), reproducing the
        // old partial-album bug. forMessage() must restore the full set.
        coEvery { uploadDao.getQueued() } returns listOf(first, third)
        coEvery { uploadDao.forMessage("album-id") } returns listOf(first, second, third)

        repo(settingsCenter, networkMonitor, uploadDao, this, d, messageDao, messageRepository)
            .processQueue()

        coVerify(exactly = 1) {
            messageDao.updateStatus("album-id", "FAILED", null, null)
        }
        coVerify(exactly = 0) { messageDao.updateMediaAlbum(any(), any(), any()) }
        coVerify(exactly = 0) { messageDao.updateMedia(any(), any(), any()) }
        coVerify(exactly = 0) { messageRepository.retry(any()) }
        coVerify(exactly = 0) { uploadDao.updateState(any(), any(), any(), any(), any()) }
    }

    @Test
    fun `unmetered network drains the queue`() = runTest {
        val d = UnconfinedTestDispatcher(testScheduler)
        val settingsCenter = mockk<SettingsCenterPreferences>()
        coEvery { settingsCenter.shouldDeferMediaUpload(any()) } returns false
        val networkMonitor = mockk<NetworkMonitor>()
        every { networkMonitor.isCurrentlyMetered() } returns false
        val uploadDao = mockk<UploadDao>(relaxed = true)
        coEvery { uploadDao.getQueued() } returns emptyList()

        repo(settingsCenter, networkMonitor, uploadDao, this, d).processQueue()

        // drainQueue() reads the queue at least once (start-of-drain + the
        // end-of-drain "pending retry" guard). The important contract is that
        // the queue IS consulted (i.e. not short-circuited by the policy).
        coVerify(atLeast = 1) { uploadDao.getQueued() }
    }
}
