package app.gagachat.feature.wallet

import app.gagachat.core.common.network.NetworkMonitor
import app.gagachat.core.common.result.AppError
import app.gagachat.core.common.result.AppResult
import app.gagachat.core.data.repository.VirtualCardRepository
import app.gagachat.core.model.VirtualCard
import app.gagachat.core.model.VirtualCardAvailability
import app.gagachat.core.model.VirtualCardInterest
import app.gagachat.core.model.VirtualCardInterestResult
import app.gagachat.core.model.VirtualCardInterestStatus
import app.gagachat.core.model.VirtualCardSnapshot
import app.gagachat.core.model.VirtualCardStatus
import app.gagachat.core.model.WalletClientFlags
import app.gagachat.core.ui.state.ScreenState
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The virtual card screen is the one place in the wallet that can make a promise
 * about money. These tests pin the honesty rules from `docs/VIRTUAL_CARD.md`:
 *
 *  - a card the user holds is always shown, even if the programme flag is off;
 * - a server refusal is shown with the server's own words, not as an error;
 * - a failed write is never reported as success;
 * - an unreachable backend never makes the screen offer a card.
 */
@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class VirtualCardViewModelTest {

    /** Holds the flows a fake repository hands back, so tests can assert on them. */
    private class Fake {
        val flags = MutableStateFlow(app.gagachat.core.model.WalletClientFlags.DISABLED)
        val cards = MutableStateFlow<List<VirtualCard>>(emptyList())
        val availability = MutableStateFlow(VirtualCardAvailability.UNAVAILABLE)
        val interest = MutableStateFlow<VirtualCardInterest?>(null)
        val busy = MutableStateFlow(false)
    }

    private fun fake(
        flags: app.gagachat.core.model.WalletClientFlags = app.gagachat.core.model.WalletClientFlags.DISABLED,
        cards: List<VirtualCard> = emptyList(),
        availability: VirtualCardAvailability = VirtualCardAvailability.UNAVAILABLE,
        interest: VirtualCardInterest? = null,
    ): Pair<VirtualCardRepository, Fake> {
        val holder = Fake()
        holder.flags.value = flags
        holder.cards.value = cards
        holder.availability.value = availability
        holder.interest.value = interest
        val repo = mockk<VirtualCardRepository>(relaxed = true)
        every { repo.flags } returns holder.flags
        every { repo.cards } returns holder.cards
        every { repo.availability } returns holder.availability
        every { repo.interest } returns holder.interest
        every { repo.busy } returns holder.busy
        every { repo.card(any()) } answers { holder.cards.value.firstOrNull { it.id == firstArg<String>() } }
        coEvery { repo.refresh() } returns AppResult.Success(Unit)
        return repo to holder
    }

    private fun monitor(online: Boolean): NetworkMonitor {
        val monitor = mockk<NetworkMonitor>(relaxed = true)
        every { monitor.isCurrentlyOnline() } returns online
        every { monitor.isOnline } returns MutableStateFlow(online)
        every { monitor.isCurrentlyMetered() } returns false
        every { monitor.isMetered } returns MutableStateFlow(false)
        return monitor
    }

    private fun content(state: ScreenState<VirtualCardUi>): VirtualCardUi {
        assertTrue("expected Content but was $state", state is ScreenState.Content)
        return (state as ScreenState.Content).data
    }

    private fun card(
        id: String = "card-1",
        status: VirtualCardStatus = VirtualCardStatus.ACTIVE,
        last4: String? = "4242",
    ) = VirtualCard(
        id = id,
        brand = "visa",
        last4 = last4,
        expMonth = 9,
        expYear = 2029,
        status = status,
        currency = "USD",
        dailyLimit = "250.00",
        createdAt = 1_800_000_000_000L,
    )

    // ---- Load ---------------------------------------------------------------

    @Test
    fun loadWithNoCardAndProgrammeOffIsWaitlistOnly() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val (repo, _) = fake()
            val vm = VirtualCardViewModel(repo, monitor(true))
            runCurrent()

            val ui = content(vm.state.value)
            assertFalse(ui.hasCard)
            assertFalse(ui.canRequest)
            assertTrue(ui.waitlistOnly)
            assertNull(ui.primaryCard)
            // The fail-closed default copy is the server's, not invented here.
            assertEquals(VirtualCardAvailability.UNAVAILABLE.message, ui.availability.message)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun heldCardIsShownEvenWhenTheProgrammeFlagIsOff() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            // The flag gates new issuance, not an instrument the user already has.
            val (repo, _) = fake(cards = listOf(card()))
            val vm = VirtualCardViewModel(repo, monitor(true))
            runCurrent()

            val ui = content(vm.state.value)
            assertTrue(ui.hasCard)
            assertFalse(ui.canRequest)
            assertFalse(ui.waitlistOnly)
            assertEquals("card-1", ui.primaryCard?.id)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun openProgrammeWithNoCardCanRequest() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val (repo, _) = fake(
                flags = WalletClientFlags(virtualCard = true),
                availability = VirtualCardAvailability(enabled = true),
            )
            val vm = VirtualCardViewModel(repo, monitor(true))
            runCurrent()

            val ui = content(vm.state.value)
            assertTrue(ui.canRequest)
            assertFalse(ui.hasCard)
            assertFalse(ui.waitlistOnly)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun failedFirstLoadBecomesAnErrorNotAnEmptyScreen() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val (repo, _) = fake()
            coEvery { repo.refresh() } returns AppResult.Failure(AppError.Server(500, "boom"))
            val vm = VirtualCardViewModel(repo, monitor(true))
            runCurrent()

            val state = vm.state.value
            assertTrue("expected Error but was $state", state is ScreenState.Error)
            assertEquals(
                "The server is having trouble. Please try again shortly.",
                (state as ScreenState.Error).message,
            )
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun offlineFirstLoadShowsTheOfflineState() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val (repo, _) = fake()
            coEvery { repo.refresh() } returns AppResult.Failure(AppError.Network())
            val vm = VirtualCardViewModel(repo, monitor(false))
            runCurrent()

            assertTrue(vm.state.value is ScreenState.Offline)
            assertTrue(vm.offline())
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun failedRefreshKeepsWhatWasAlreadyLoaded() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val (repo, holder) = fake(
                cards = listOf(card()),
                availability = VirtualCardAvailability(enabled = true),
            )
            val vm = VirtualCardViewModel(repo, monitor(true))
            runCurrent()
            assertEquals(1, content(vm.state.value).cards.size)

            coEvery { repo.refresh() } returns AppResult.Failure(AppError.Network())
            vm.refresh()
            runCurrent()

            // The card is still on screen; only a banner mentions the failure.
            assertEquals(1, content(vm.state.value).cards.size)
            assertEquals(
                "Couldn't refresh your card. Showing what was already loaded.",
                vm.message.value,
            )
            assertEquals("card-1", holder.cards.value.first().id)
        } finally {
            Dispatchers.resetMain()
        }
    }

    // ---- Requesting a card --------------------------------------------------

    @Test
    fun refusalIsRenderedVerbatimAndIsNotAnError() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val refusal = VirtualCardAvailability(
                enabled = false,
                reason = "KYC_REQUIRED",
                message = "Verify your identity before we can issue a card.",
            )
            val (repo, _) = fake()
            coEvery { repo.requestCard() } returns AppResult.Success(
                VirtualCardSnapshot(availability = refusal, cards = emptyList()),
            )
            val vm = VirtualCardViewModel(repo, monitor(true))
            runCurrent()

            vm.requestCard()
            runCurrent()

            val ui = content(vm.state.value)
            assertEquals("KYC_REQUIRED", ui.availability.reason)
            assertEquals("Verify your identity before we can issue a card.", ui.availability.message)
            // A refusal is a successful round trip, so it must not become an Error.
            assertFalse(vm.state.value is ScreenState.Error)
            assertEquals("Verify your identity before we can issue a card.", vm.message.value)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun successfulRequestAnnouncesTheCard() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val issued = card()
            val (repo, _) = fake()
            coEvery { repo.requestCard() } returns AppResult.Success(
                VirtualCardSnapshot(
                    availability = VirtualCardAvailability(enabled = true),
                    cards = listOf(issued),
                ),
            )
            val vm = VirtualCardViewModel(repo, monitor(true))
            runCurrent()

            vm.requestCard()
            runCurrent()

            assertEquals("Your virtual card is ready.", vm.message.value)
            assertEquals("card-1", content(vm.state.value).primaryCard?.id)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun failedRequestIsReportedAsAFailure() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val (repo, _) = fake()
            coEvery { repo.requestCard() } returns AppResult.Failure(AppError.Network())
            val vm = VirtualCardViewModel(repo, monitor(true))
            runCurrent()

            vm.requestCard()
            runCurrent()

            assertEquals(
                "No internet connection. Please check your network and try again.",
                vm.message.value,
            )
            assertFalse(content(vm.state.value).hasCard)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun requestIsNotRepeatedWhileBusy() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val (repo, holder) = fake()
            coEvery { repo.requestCard() } returns AppResult.Success(
                VirtualCardSnapshot(VirtualCardAvailability(enabled = false), emptyList()),
            )
            val vm = VirtualCardViewModel(repo, monitor(true))
            runCurrent()

            holder.busy.value = true
            vm.requestCard()
            runCurrent()
            coVerify(exactly = 0) { repo.requestCard() }

            holder.busy.value = false
            vm.requestCard()
            runCurrent()
            coVerify(exactly = 1) { repo.requestCard() }
        } finally {
            Dispatchers.resetMain()
        }
    }

    // ---- Waitlist -----------------------------------------------------------

    @Test
    fun joiningTheWaitlistReportsTheList() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val (repo, _) = fake()
            coEvery { repo.joinWaitlist(any()) } returns AppResult.Success(
                VirtualCardInterestResult(
                    recorded = true,
                    alreadyRegistered = false,
                    interest = VirtualCardInterest(status = VirtualCardInterestStatus.WAITING),
                ),
            )
            val vm = VirtualCardViewModel(repo, monitor(true))
            runCurrent()

            vm.joinWaitlist("please")
            runCurrent()

            assertEquals(
                "You're on the list. We'll let you know when cards open.",
                vm.message.value,
            )
            assertEquals(
                VirtualCardInterestStatus.WAITING,
                content(vm.state.value).interest?.status,
            )
            coVerify(exactly = 1) { repo.joinWaitlist("please") }
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun alreadyRegisteredSaysSoInsteadOfPretending() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val (repo, _) = fake()
            coEvery { repo.joinWaitlist(any()) } returns AppResult.Success(
                VirtualCardInterestResult(
                    recorded = true,
                    alreadyRegistered = true,
                    interest = VirtualCardInterest(status = VirtualCardInterestStatus.WAITING),
                ),
            )
            val vm = VirtualCardViewModel(repo, monitor(true))
            runCurrent()

            vm.joinWaitlist(null)
            runCurrent()

            assertEquals(
                "You're already on the list. We'll let you know when cards open.",
                vm.message.value,
            )
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun failedWaitlistWriteLeavesNoInterestAndSaysItFailed() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val (repo, _) = fake()
            coEvery { repo.joinWaitlist(any()) } returns AppResult.Failure(
                AppError.Server(503, "We could not save your request. Please try again."),
            )
            val vm = VirtualCardViewModel(repo, monitor(true))
            runCurrent()

            vm.joinWaitlist("please")
            runCurrent()

            // The crucial assertion: no invented waitlist row on a failed write.
            assertNull(content(vm.state.value).interest)
            assertEquals(
                "The server is having trouble. Please try again shortly.",
                vm.message.value,
            )
        } finally {
            Dispatchers.resetMain()
        }
    }

    // ---- Small behaviours ---------------------------------------------------

    @Test
    fun consumeMessageClearsTheBanner() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val (repo, _) = fake()
            coEvery { repo.requestCard() } returns AppResult.Failure(AppError.Network())
            val vm = VirtualCardViewModel(repo, monitor(true))
            runCurrent()

            vm.requestCard()
            runCurrent()
            assertTrue(vm.message.value != null)

            vm.consumeMessage()
            assertNull(vm.message.value)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun cardLookupOnlyResolvesHeldCards() = runTest {
        Dispatchers.setMain(StandardTestDispatcher(testScheduler))
        try {
            val (repo, _) = fake(cards = listOf(card(id = "card-1")))
            val vm = VirtualCardViewModel(repo, monitor(true))
            runCurrent()

            assertEquals("card-1", vm.card("card-1")?.id)
            assertNull(vm.card("card-2"))
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun displayModelNeverInventsCardFacts() {
        // No digits from the issuer: neutral placeholder, never a fake number.
        val blank = VirtualCard(id = "c", last4 = null, expMonth = null, expYear = null)
        assertEquals("\u2022\u2022\u2022\u2022 \u2022\u2022\u2022\u2022", blank.maskedNumber)
        assertNull(blank.expiryLabel)
        assertEquals("Virtual card", blank.brandLabel)
        assertFalse(blank.isUsable)

        // A short last4 is not a last4.
        assertEquals(
            "\u2022\u2022\u2022\u2022 \u2022\u2022\u2022\u2022",
            blank.copy(last4 = "42").maskedNumber,
        )

        // An impossible month is not rendered as a plausible expiry.
        assertNull(blank.copy(expMonth = 13, expYear = 2029).expiryLabel)

        val real = card()
        assertEquals("\u2022\u2022\u2022\u2022 4242", real.maskedNumber)
        assertEquals("09/29", real.expiryLabel)
        assertEquals("Visa", real.brandLabel)
        assertTrue(real.isUsable)
        assertTrue(VirtualCardStatus.CANCELLED.isTerminal)
        assertFalse(VirtualCardStatus.ACTIVE.isTerminal)
    }
}
