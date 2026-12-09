package app.gagachat.feature.groups

import androidx.lifecycle.SavedStateHandle
import app.gagachat.core.common.network.NetworkMonitor
import app.gagachat.core.common.result.AppError
import app.gagachat.core.common.result.AppResult
import app.gagachat.core.data.repository.AuthRepository
import app.gagachat.core.data.repository.GroupRepository
import app.gagachat.core.model.EventRsvp
import app.gagachat.core.model.GroupEvent
import app.gagachat.core.network.session.AuthSession
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import io.mockk.slot
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/**
 * Behaviour of the group calendar.
 *
 * The interesting parts are all local: the ViewModel is the only thing standing
 * between a mis-tapped date picker and a request the server would reject, and it
 * also has to keep the list in the order the screen renders (soonest first)
 * after an optimistic insert.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class GroupEventsViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val groupId = "g1"

    private lateinit var groupRepository: GroupRepository
    private lateinit var authRepository: AuthRepository
    private lateinit var networkMonitor: NetworkMonitor

    private fun event(id: String, startsAt: Long, rsvps: Map<String, EventRsvp> = emptyMap()) = GroupEvent(
        id = id,
        groupId = groupId,
        createdBy = "me",
        title = "Event $id",
        startsAt = startsAt,
        rsvps = rsvps,
    )

    private fun newViewModel(): GroupEventsViewModel {
        every { authRepository.sessionFlow } returns MutableStateFlow(
            AuthSession(
                userId = "me",
                accessToken = "t",
                refreshToken = "r",
                expiresAtMillis = Long.MAX_VALUE,
            ),
        )
        return GroupEventsViewModel(            groupRepository = groupRepository,
            authRepository = authRepository,
            networkMonitor = networkMonitor,
            savedStateHandle = SavedStateHandle(mapOf(GroupsRoutes.ARG_GROUP_ID to groupId)),
        )
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        groupRepository = mockk(relaxed = true)
        authRepository = mockk(relaxed = true)
        networkMonitor = mockk(relaxed = true)
        // Default to online so each test only has to stub the offline case.
        every { networkMonitor.isCurrentlyOnline() } returns true
        coEvery { groupRepository.getEvents(groupId) } returns AppResult.Success(emptyList())
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // ---- loading ------------------------------------------------------------

    @Test fun eventsLoadOnCreation() = runTest(dispatcher) {
        coEvery { groupRepository.getEvents(groupId) } returns
            AppResult.Success(listOf(event("e1", 100L), event("e2", 200L)))

        val viewModel = newViewModel()
        advanceUntilIdle()

        assertEquals(listOf("e1", "e2"), viewModel.state.value.events.map { it.id })
        assertFalse(viewModel.state.value.isLoading)
        assertNull(viewModel.state.value.errorMessage)
    }

    @Test fun anOfflineFailureUsesTheOfflineCopy() = runTest(dispatcher) {
        coEvery { groupRepository.getEvents(groupId) } returns AppResult.Failure(AppError.Network())
        every { networkMonitor.isCurrentlyOnline() } returns false

        val viewModel = newViewModel()
        advanceUntilIdle()

        assertEquals(
            "You're offline. Events will load when you reconnect.",
            viewModel.state.value.errorMessage,
        )
        assertFalse(viewModel.state.value.isLoading)
    }

    @Test fun anOnlineFailureUsesTheGenericCopy() = runTest(dispatcher) {
        coEvery { groupRepository.getEvents(groupId) } returns AppResult.Failure(AppError.Network())

        val viewModel = newViewModel()
        advanceUntilIdle()

        assertEquals(
            "No internet connection. Please check your network and try again.",
            viewModel.state.value.errorMessage,
        )
    }

    // ---- create validation --------------------------------------------------

    @Test fun aBlankTitleIsRejectedWithoutACall() = runTest(dispatcher) {
        val viewModel = newViewModel()
        advanceUntilIdle()

        viewModel.createEvent(
            title = "   ",
            startsAt = 100L,
            endsAt = null,
            description = null,
            location = null,
            onCreated = {},
        )
        advanceUntilIdle()

        assertEquals("Give the event a title.", viewModel.state.value.errorMessage)
        assertFalse(viewModel.state.value.isSaving)
        coVerify(exactly = 0) { groupRepository.createEvent(any(), any(), any(), any(), any(), any()) }
    }

    @Test fun anEndBeforeTheStartIsRejectedWithoutACall() = runTest(dispatcher) {
        val viewModel = newViewModel()
        advanceUntilIdle()

        viewModel.createEvent(
            title = "Standup",
            startsAt = 500L,
            endsAt = 400L,
            description = null,
            location = null,
            onCreated = {},
        )
        advanceUntilIdle()

        assertEquals("The event can't end before it starts.", viewModel.state.value.errorMessage)
        assertFalse(viewModel.state.value.isSaving)
        coVerify(exactly = 0) { groupRepository.createEvent(any(), any(), any(), any(), any(), any()) }
    }

    @Test fun anEndEqualToTheStartIsAllowed() = runTest(dispatcher) {
        coEvery { groupRepository.createEvent(any(), any(), any(), any(), any(), any()) } returns
            AppResult.Success(event("e9", 500L))

        val viewModel = newViewModel()
        advanceUntilIdle()
        viewModel.createEvent(
            title = "Standup",
            startsAt = 500L,
            endsAt = 500L,
            description = null,
            location = null,
            onCreated = {},
        )
        advanceUntilIdle()

        assertNull(viewModel.state.value.errorMessage)
        assertEquals(listOf("e9"), viewModel.state.value.events.map { it.id })
    }

    @Test fun theTitleIsTrimmedBeforeItIsSent() = runTest(dispatcher) {
        val title = slot<String>()
        coEvery { groupRepository.createEvent(any(), capture(title), any(), any(), any(), any()) } returns
            AppResult.Success(event("e9", 500L))

        val viewModel = newViewModel()
        advanceUntilIdle()
        viewModel.createEvent(
            title = "  Standup  ",
            startsAt = 500L,
            endsAt = null,
            description = null,
            location = null,
            onCreated = {},
        )
        advanceUntilIdle()

        assertEquals("Standup", title.captured)
    }

    // ---- create effects -----------------------------------------------------

    @Test fun aCreatedEventIsInsertedInStartOrder() = runTest(dispatcher) {
        coEvery { groupRepository.getEvents(groupId) } returns
            AppResult.Success(listOf(event("early", 100L), event("late", 900L)))
        coEvery { groupRepository.createEvent(any(), any(), any(), any(), any(), any()) } returns
            AppResult.Success(event("middle", 500L))

        val viewModel = newViewModel()
        advanceUntilIdle()
        viewModel.createEvent(
            title = "Middle",
            startsAt = 500L,
            endsAt = null,
            description = null,
            location = null,
            onCreated = {},
        )
        advanceUntilIdle()

        assertEquals(listOf("early", "middle", "late"), viewModel.state.value.events.map { it.id })
        assertEquals("Event added", viewModel.state.value.noticeMessage)
    }

    @Test fun aFailedCreateSurfacesTheMessageAndReleasesTheComposer() = runTest(dispatcher) {
        coEvery { groupRepository.createEvent(any(), any(), any(), any(), any(), any()) } returns
            AppResult.Failure(AppError.Server(500))

        val viewModel = newViewModel()
        advanceUntilIdle()
        viewModel.createEvent(
            title = "Standup",
            startsAt = 500L,
            endsAt = null,
            description = null,
            location = null,
            onCreated = {},
        )
        advanceUntilIdle()

        assertEquals(
            "The server is having trouble. Please try again shortly.",
            viewModel.state.value.errorMessage,
        )
        assertFalse(viewModel.state.value.isSaving)
    }

    // ---- rsvp ---------------------------------------------------------------

    @Test fun anRsvpUpdatesOnlyTheMatchingEvent() = runTest(dispatcher) {
        coEvery { groupRepository.getEvents(groupId) } returns
            AppResult.Success(listOf(event("e1", 100L), event("e2", 200L)))
        coEvery { groupRepository.rsvpEvent("e1", EventRsvp.GOING) } returns
            AppResult.Success(mapOf("me" to EventRsvp.GOING))

        val viewModel = newViewModel()
        advanceUntilIdle()
        viewModel.rsvp("e1", EventRsvp.GOING)
        advanceUntilIdle()

        assertEquals(mapOf("me" to EventRsvp.GOING), viewModel.state.value.events.first { it.id == "e1" }.rsvps)
        assertTrue(viewModel.state.value.events.first { it.id == "e2" }.rsvps.isEmpty())
        assertEquals("Your RSVP was saved", viewModel.state.value.noticeMessage)
    }

    @Test fun aFailedRsvpSurfacesTheMessage() = runTest(dispatcher) {
        coEvery { groupRepository.getEvents(groupId) } returns AppResult.Success(listOf(event("e1", 100L)))
        coEvery { groupRepository.rsvpEvent(any(), any()) } returns AppResult.Failure(AppError.Forbidden())

        val viewModel = newViewModel()
        advanceUntilIdle()
        viewModel.rsvp("e1", EventRsvp.MAYBE)
        advanceUntilIdle()

        assertEquals("You don't have permission to do that.", viewModel.state.value.errorMessage)
        assertFalse(viewModel.state.value.isSaving)
    }

    // ---- delete -------------------------------------------------------------

    @Test fun deletingAnEventRemovesItFromTheList() = runTest(dispatcher) {
        coEvery { groupRepository.getEvents(groupId) } returns
            AppResult.Success(listOf(event("e1", 100L), event("e2", 200L)))
        coEvery { groupRepository.deleteEvent("e1") } returns AppResult.Success(true)

        val viewModel = newViewModel()
        advanceUntilIdle()
        viewModel.deleteEvent("e1")
        advanceUntilIdle()

        assertEquals(listOf("e2"), viewModel.state.value.events.map { it.id })
        assertEquals("Event deleted", viewModel.state.value.noticeMessage)
    }

    @Test fun deletingAnEventThatIsAlreadyGoneReportsItAndKeepsTheList() = runTest(dispatcher) {
        coEvery { groupRepository.getEvents(groupId) } returns AppResult.Success(listOf(event("e1", 100L)))
        coEvery { groupRepository.deleteEvent("e1") } returns AppResult.Success(false)

        val viewModel = newViewModel()
        advanceUntilIdle()
        viewModel.deleteEvent("e1")
        advanceUntilIdle()

        assertEquals(listOf("e1"), viewModel.state.value.events.map { it.id })
        assertEquals("That event no longer exists.", viewModel.state.value.errorMessage)
        assertNull(viewModel.state.value.noticeMessage)
    }

    // ---- busy guard ---------------------------------------------------------

    @Test fun rsvpAndDeleteAreIgnoredWhileASaveIsInFlight() = runTest(dispatcher) {
        coEvery { groupRepository.createEvent(any(), any(), any(), any(), any(), any()) } coAnswers {
            awaitCancellation()
        }

        val viewModel = newViewModel()
        advanceUntilIdle()
        viewModel.createEvent(
            title = "Standup",
            startsAt = 500L,
            endsAt = null,
            description = null,
            location = null,
            onCreated = {},
        )
        advanceUntilIdle()
        assertTrue(viewModel.state.value.isSaving)

        viewModel.rsvp("e1", EventRsvp.GOING)
        viewModel.deleteEvent("e1")
        advanceUntilIdle()

        coVerify(exactly = 0) { groupRepository.rsvpEvent(any(), any()) }
        coVerify(exactly = 0) { groupRepository.deleteEvent(any()) }
    }

    // ---- messages -----------------------------------------------------------

    @Test fun clearMessagesClearsBothSlots() = runTest(dispatcher) {
        coEvery { groupRepository.deleteEvent("e1") } returns AppResult.Success(false)

        val viewModel = newViewModel()
        advanceUntilIdle()
        viewModel.deleteEvent("e1")
        advanceUntilIdle()
        assertEquals("That event no longer exists.", viewModel.state.value.errorMessage)

        viewModel.clearMessages()

        assertNull(viewModel.state.value.errorMessage)
        assertNull(viewModel.state.value.noticeMessage)
    }
}
