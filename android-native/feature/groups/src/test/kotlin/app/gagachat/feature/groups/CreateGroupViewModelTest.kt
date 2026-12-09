package app.gagachat.feature.groups

import app.gagachat.core.common.result.AppError
import app.gagachat.core.common.result.AppResult
import app.gagachat.core.data.repository.FriendsRepository
import app.gagachat.core.data.repository.GroupRepository
import app.gagachat.core.model.CircleType
import app.gagachat.core.model.Friend
import app.gagachat.core.model.Group
import app.gagachat.core.model.GroupDraftRules
import app.gagachat.core.model.User
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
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
 * Behaviour of the "new group" composer.
 *
 * `GroupDraftRulesTest` already covers the pure validation strings. What it
 * cannot cover is the ViewModel's own guards, which are where the real defects
 * live: a draft that is still being submitted must not accept edits, the
 * invitee cap has to be enforced *while toggling* (not only at submit), and a
 * failed submit must leave the composer usable rather than stuck in
 * `isCreating`.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class CreateGroupViewModelTest {

    private val dispatcher = StandardTestDispatcher()

    private lateinit var groupRepository: GroupRepository
    private lateinit var friendsRepository: FriendsRepository

    private fun friend(id: String) = Friend(user = User(id = id, displayName = "Person $id"))

    private fun newViewModel(friends: List<Friend> = listOf(friend("u1"), friend("u2"))): CreateGroupViewModel {
        // The constructor's `init` already collects `friends`, so the stub has to
        // be in place before the ViewModel is built.
        every { friendsRepository.friends } returns MutableStateFlow(friends)
        return CreateGroupViewModel(groupRepository, friendsRepository)
    }

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        groupRepository = mockk(relaxed = true)
        friendsRepository = mockk(relaxed = true)
        every { friendsRepository.friends } returns MutableStateFlow(emptyList())
        coEvery { friendsRepository.refresh() } returns AppResult.Success(Unit)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    // ---- friends loading ----------------------------------------------------

    @Test fun friendsLoadOnCreation() = runTest(dispatcher) {
        val viewModel = newViewModel(listOf(friend("u1"), friend("u2")))
        advanceUntilIdle()

        assertEquals(listOf("u1", "u2"), viewModel.state.value.friends.map { it.user.id })
        assertFalse(viewModel.state.value.isLoadingFriends)
        assertNull(viewModel.state.value.friendsError)
        coVerify(exactly = 1) { friendsRepository.refresh() }
    }

    @Test fun aFailedFriendRefreshSurfacesAMessageAndStopsSpinning() = runTest(dispatcher) {
        coEvery { friendsRepository.refresh() } returns AppResult.Failure(AppError.Network())
        val viewModel = newViewModel()
        advanceUntilIdle()

        assertFalse(viewModel.state.value.isLoadingFriends)
        assertEquals(
            "No internet connection. Please check your network and try again.",
            viewModel.state.value.friendsError,
        )
    }

    @Test fun retryClearsThePreviousFriendError() = runTest(dispatcher) {
        coEvery { friendsRepository.refresh() } returns AppResult.Failure(AppError.Network())
        val viewModel = newViewModel()
        advanceUntilIdle()
        assertEquals(
            "No internet connection. Please check your network and try again.",
            viewModel.state.value.friendsError,
        )

        coEvery { friendsRepository.refresh() } returns AppResult.Success(Unit)
        viewModel.refreshFriends()
        advanceUntilIdle()

        assertNull(viewModel.state.value.friendsError)
    }

    // ---- draft editing ------------------------------------------------------

    @Test fun nameAndDescriptionAreTruncatedAtTheDocumentedLimits() = runTest(dispatcher) {
        val viewModel = newViewModel()
        advanceUntilIdle()

        viewModel.onNameChange("n".repeat(GroupDraftRules.MAX_NAME + 40))
        viewModel.onDescriptionChange("d".repeat(GroupDraftRules.MAX_DESCRIPTION + 40))

        assertEquals(GroupDraftRules.MAX_NAME, viewModel.state.value.name.length)
        assertEquals(GroupDraftRules.MAX_DESCRIPTION, viewModel.state.value.description.length)
    }

    @Test fun editingClearsAPreviousValidationError() = runTest(dispatcher) {
        val viewModel = newViewModel()
        advanceUntilIdle()

        viewModel.create(onCreated = {})
        advanceUntilIdle()
        assertEquals("Enter a group name", viewModel.state.value.error)

        viewModel.onNameChange("Weekend crew")

        assertNull(viewModel.state.value.error)
    }

    @Test fun circleTypeCanBeChanged() = runTest(dispatcher) {
        val viewModel = newViewModel()
        advanceUntilIdle()

        viewModel.onCircleTypeChange(CircleType.FAMILY)

        assertEquals(CircleType.FAMILY, viewModel.state.value.circleType)
    }

    // ---- member selection ---------------------------------------------------

    @Test fun togglingAKnownFriendSelectsThenDeselects() = runTest(dispatcher) {
        val viewModel = newViewModel()
        advanceUntilIdle()

        viewModel.toggleMember("u1")
        assertEquals(setOf("u1"), viewModel.state.value.selectedIds)

        viewModel.toggleMember("u1")
        assertTrue(viewModel.state.value.selectedIds.isEmpty())
    }

    @Test fun togglingAnUnknownUserIsIgnored() = runTest(dispatcher) {
        val viewModel = newViewModel()
        advanceUntilIdle()

        viewModel.toggleMember("stranger")

        assertTrue(viewModel.state.value.selectedIds.isEmpty())
        assertNull(viewModel.state.value.error)
    }

    @Test fun theInviteeCapIsEnforcedWhileToggling() = runTest(dispatcher) {
        // One more friend than the cap allows, so the last one must be refused.
        val friends = (1..(GroupDraftRules.MAX_INVITEES + 1)).map { friend("u$it") }
        val viewModel = newViewModel(friends)
        advanceUntilIdle()

        friends.forEach { viewModel.toggleMember(it.user.id) }

        assertEquals(GroupDraftRules.MAX_INVITEES, viewModel.state.value.selectedIds.size)
        assertEquals(
            "Choose up to ${GroupDraftRules.MAX_INVITEES} people",
            viewModel.state.value.error,
        )
        assertFalse(viewModel.state.value.selectedIds.contains("u${GroupDraftRules.MAX_INVITEES + 1}"))
    }

    @Test fun deselectingAtTheCapIsStillAllowed() = runTest(dispatcher) {
        val friends = (1..GroupDraftRules.MAX_INVITEES).map { friend("u$it") }
        val viewModel = newViewModel(friends)
        advanceUntilIdle()

        friends.forEach { viewModel.toggleMember(it.user.id) }
        viewModel.toggleMember("u1")

        assertEquals(GroupDraftRules.MAX_INVITEES - 1, viewModel.state.value.selectedIds.size)
    }

    // ---- submit -------------------------------------------------------------

    @Test fun submittingABlankNameNeverCallsTheRepository() = runTest(dispatcher) {
        val viewModel = newViewModel()
        advanceUntilIdle()

        viewModel.create(onCreated = {})
        advanceUntilIdle()

        assertEquals("Enter a group name", viewModel.state.value.error)
        assertFalse(viewModel.state.value.isCreating)
        coVerify(exactly = 0) { groupRepository.createGroup(any(), any(), any(), any()) }
    }

    @Test fun aSuccessfulSubmitReportsTheNewGroupId() = runTest(dispatcher) {
        var createdId: String? = null
        coEvery {
            groupRepository.createGroup(any(), any(), any(), any())
        } returns AppResult.Success(Group(id = "g1", name = "Weekend crew"))

        val viewModel = newViewModel()
        advanceUntilIdle()
        viewModel.onNameChange("Weekend crew")
        viewModel.toggleMember("u1")
        viewModel.create(onCreated = { createdId = it })
        advanceUntilIdle()

        assertEquals("g1", createdId)
        assertFalse(viewModel.state.value.isCreating)
        assertNull(viewModel.state.value.error)
    }

    @Test fun aBlankDescriptionIsSentAsNull() = runTest(dispatcher) {
        coEvery {
            groupRepository.createGroup(any(), any(), any(), any())
        } returns AppResult.Success(Group(id = "g1", name = "Weekend crew"))

        val viewModel = newViewModel()
        advanceUntilIdle()
        viewModel.onNameChange("Weekend crew")
        viewModel.onDescriptionChange("   ")
        viewModel.create(onCreated = {})
        advanceUntilIdle()

        // A whitespace-only description must reach the server as `null`, not as
        // a blank string that renders as an empty subtitle in the chat list.
        coVerify(exactly = 1) { groupRepository.createGroup(any(), null, any(), any()) }
    }

    @Test fun aFailedSubmitSurfacesTheMessageAndReleasesTheComposer() = runTest(dispatcher) {
        coEvery {
            groupRepository.createGroup(any(), any(), any(), any())
        } returns AppResult.Failure(AppError.Server(500))

        val viewModel = newViewModel()
        advanceUntilIdle()
        viewModel.onNameChange("Weekend crew")
        viewModel.create(onCreated = {})
        advanceUntilIdle()

        assertEquals("The server is having trouble. Please try again shortly.", viewModel.state.value.error)
        assertFalse(viewModel.state.value.isCreating)
    }

    @Test fun editsAndTogglesAreIgnoredWhileSubmitting() = runTest(dispatcher) {
        // A create that never completes keeps the ViewModel in `isCreating`.
        coEvery { groupRepository.createGroup(any(), any(), any(), any()) } coAnswers {
            kotlinx.coroutines.awaitCancellation()
        }

        val viewModel = newViewModel()
        advanceUntilIdle()
        viewModel.onNameChange("Weekend crew")
        viewModel.create(onCreated = {})
        advanceUntilIdle()
        assertTrue(viewModel.state.value.isCreating)

        viewModel.onNameChange("Renamed mid-flight")
        viewModel.onDescriptionChange("Added mid-flight")
        viewModel.onCircleTypeChange(CircleType.WORK)
        viewModel.toggleMember("u1")

        assertEquals("Weekend crew", viewModel.state.value.name)
        assertEquals("", viewModel.state.value.description)
        assertEquals(CircleType.GENERAL, viewModel.state.value.circleType)
        assertTrue(viewModel.state.value.selectedIds.isEmpty())
    }

    @Test fun aSecondSubmitWhileInFlightIsIgnored() = runTest(dispatcher) {
        coEvery { groupRepository.createGroup(any(), any(), any(), any()) } coAnswers {
            kotlinx.coroutines.awaitCancellation()
        }

        val viewModel = newViewModel()
        advanceUntilIdle()
        viewModel.onNameChange("Weekend crew")
        viewModel.create(onCreated = {})
        advanceUntilIdle()
        viewModel.create(onCreated = {})
        advanceUntilIdle()

        coVerify(exactly = 1) { groupRepository.createGroup(any(), any(), any(), any()) }
    }
}
