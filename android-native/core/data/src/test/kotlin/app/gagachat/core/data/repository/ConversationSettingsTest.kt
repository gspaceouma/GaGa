package app.gagachat.core.data.repository

import app.gagachat.core.common.di.DispatcherProvider
import app.gagachat.core.database.dao.ConversationDao
import app.gagachat.core.network.rest.SupabaseRestApi
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.mockk
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class ConversationSettingsTest {
    private val dao = mockk<ConversationDao>(relaxed = true)
    private val api = mockk<SupabaseRestApi>()
    private val dispatchers = object : DispatcherProvider {
        override val main = Dispatchers.Unconfined
        override val io = Dispatchers.Unconfined
        override val default = Dispatchers.Unconfined
        override val computation = Dispatchers.Unconfined
    }
    private fun repository() = DefaultConversationRepository(
        dao, mockk(), mockk(), api, mockk(), mockk(), dispatchers,
    )

    @Test fun failedPinDoesNotChangeCachedOrAnotherChatState() = runTest {
        coEvery { api.updateConversationFlags("chat", pinned = true) } throws IllegalStateException("offline")
        assertTrue(runCatching { repository().setPinned("chat", true) }.isFailure)
        coVerify(exactly = 0) { dao.setPinned(any(), any()) }
    }
    @Test fun failedMuteDoesNotPretendNotificationsAreMuted() = runTest {
        coEvery { api.updateConversationFlags("chat", muted = true) } throws IllegalStateException("denied")
        assertTrue(runCatching { repository().setMuted("chat", true) }.isFailure)
        coVerify(exactly = 0) { dao.setMuted(any(), any()) }
    }
    @Test fun successfulPinAndUnmuteAreConfirmedBeforeCacheChanges() = runTest {
        coEvery { api.updateConversationFlags("chat", pinned = true) } returns Unit
        coEvery { api.updateConversationFlags("chat", muted = false) } returns Unit
        val repository = repository()
        repository.setPinned("chat", true)
        repository.setMuted("chat", false)
        coVerifyOrder {
            api.updateConversationFlags("chat", pinned = true)
            dao.setPinned("chat", true)
            api.updateConversationFlags("chat", muted = false)
            dao.setMuted("chat", false)
        }
    }
    @Test fun cancellationIsPropagatedAndDoesNotChangeTheCache() = runTest {
        val cancelled = CancellationException("signed out")
        coEvery { api.updateConversationFlags("chat", muted = true) } throws cancelled
        assertSame(cancelled, runCatching { repository().setMuted("chat", true) }.exceptionOrNull())
        coVerify(exactly = 0) { dao.setMuted(any(), any()) }
    }
}
