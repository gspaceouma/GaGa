package app.gagachat.feature.wallet

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.gagachat.core.common.network.NetworkMonitor
import app.gagachat.core.common.result.AppResult
import app.gagachat.core.data.repository.VirtualCardRepository
import app.gagachat.core.model.VirtualCard
import app.gagachat.core.model.VirtualCardAvailability
import app.gagachat.core.model.VirtualCardInterest
import app.gagachat.core.model.VirtualCardInterestResult
import app.gagachat.core.model.WalletClientFlags
import app.gagachat.core.ui.state.ScreenState
import app.gagachat.core.ui.util.toScreenStateError
import app.gagachat.core.ui.util.toUserMessage
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * What the card screen renders.
 *
 * [availability] is the server's verdict, including its own reason code and
 * user-facing sentence. The UI must not paraphrase it into something more
 * optimistic: if the server says cards are off, the screen says so.
 */
data class VirtualCardUi(
    val cards: List<VirtualCard>,
    val availability: VirtualCardAvailability,
    val interest: VirtualCardInterest?,
    val flags: WalletClientFlags,
) {
    /** True when the user already holds at least one card. */
    val hasCard: Boolean get() = cards.isNotEmpty()

    /** True when the programme is open and the user has no card yet. */
    val canRequest: Boolean get() = availability.enabled && cards.isEmpty()

    /** True when there is nothing to offer but a waitlist. */
    val waitlistOnly: Boolean get() = !availability.enabled && cards.isEmpty()

    /** The single card this screen details, when there is exactly one. */
    val primaryCard: VirtualCard? get() = cards.firstOrNull()
}

/**
 * Virtual card screen: read the card, request one, or join the waitlist.
 *
 * There is deliberately no "add money to card" action here. Funding a card is
 * gated by a separate server flag and a separate regulated approval; until both
 * exist the screen must not offer it. See `docs/VIRTUAL_CARD.md`.
 */
@HiltViewModel
class VirtualCardViewModel @Inject constructor(
    private val repository: VirtualCardRepository,
    private val networkMonitor: NetworkMonitor,
) : ViewModel() {

    private val _state = MutableStateFlow<ScreenState<VirtualCardUi>>(ScreenState.Initial)
    val state: StateFlow<ScreenState<VirtualCardUi>> = _state.asStateFlow()

    /** One-shot banner text (success or failure). */
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message.asStateFlow()

    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    /** True while a request or waitlist write is in flight. */
    val busy: StateFlow<Boolean> = repository.busy

    private var loadJob: Job? = null

    init {
        viewModelScope.launch {
            repository.cards.collect { cards -> publish(cards) }
        }
        viewModelScope.launch {
            repository.availability.collect { availability -> publish(availability = availability) }
        }
        viewModelScope.launch {
            repository.interest.collect { interest -> publish(interest = interest) }
        }
        load()
    }

    /**
     * Rebuilds the screen state from the repository flows.
     *
     * The three flows are collected separately, so each emission merges into the
     * current snapshot instead of overwriting the others with stale values.
     */
    private fun publish(
        cards: List<VirtualCard>? = null,
        availability: VirtualCardAvailability? = null,
        interest: VirtualCardInterest? = null,
        replaceInterest: Boolean = false,
    ) {
        val current = (_state.value as? ScreenState.Content)?.data
        val next = VirtualCardUi(
            cards = cards ?: current?.cards ?: emptyList(),
            availability = availability ?: current?.availability ?: VirtualCardAvailability.UNAVAILABLE,
            interest = if (replaceInterest) interest else (interest ?: current?.interest),
            flags = repository.flags.value,
        )
        // The repository flows emit their fail-closed defaults before the first
        // load finishes. Do not turn "still loading" into "loaded, nothing here".
        if (current == null && next.cards.isEmpty() && !next.availability.enabled &&
            _state.value is ScreenState.Initial
        ) {
            return
        }
        _state.value = ScreenState.Content(next)
    }

    private fun load() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _message.value = null
            val hadContent = _state.value is ScreenState.Content
            if (!hadContent) _state.value = ScreenState.Loading else _refreshing.value = true
            try {
                when (val result = repository.refresh()) {
                    is AppResult.Success -> {
                        val ui = VirtualCardUi(
                            cards = repository.cards.value,
                            availability = repository.availability.value,
                            interest = repository.interest.value,
                            flags = repository.flags.value,
                        )
                        _state.value = ScreenState.Content(ui)
                    }
                    is AppResult.Failure -> {
                        if (_state.value !is ScreenState.Content) {
                            _state.value = result.error.toScreenStateError(networkMonitor.isCurrentlyOnline())
                        } else {
                            _message.value = "Couldn't refresh your card. Showing what was already loaded."
                        }
                    }
                    AppResult.Loading -> Unit
                }
            } finally {
                _refreshing.value = false
            }
        }
    }

    fun refresh() = load()

    /**
     * Asks the server for a card.
     *
     * A refusal is *not* an error: the server answered, and the answer is "not
     * for you yet, because X". That reason is shown verbatim.
     */
    fun requestCard() {
        if (busy.value) return
        viewModelScope.launch {
            when (val result = repository.requestCard()) {
                is AppResult.Success -> {
                    val snapshot = result.data
                    _state.value = ScreenState.Content(
                        VirtualCardUi(
                            cards = snapshot.cards,
                            availability = snapshot.availability,
                            interest = repository.interest.value,
                            flags = repository.flags.value,
                        ),
                    )
                    _message.value = when {
                        snapshot.cards.isNotEmpty() -> "Your virtual card is ready."
                        snapshot.availability.message != null -> snapshot.availability.message
                        else -> "A card can't be issued right now."
                    }
                }
                is AppResult.Failure -> _message.value = result.error.toUserMessage()
                AppResult.Loading -> Unit
            }
        }
    }

    /**
     * Joins the waitlist. Only reports success when the server confirmed the
     * row; a failed write is a failure, never a cheerful "you're on the list".
     */
    fun joinWaitlist(note: String? = null) {
        if (busy.value) return
        viewModelScope.launch {
            when (val result = repository.joinWaitlist(note)) {
                is AppResult.Success -> {
                    val interest: VirtualCardInterestResult = result.data
                    _state.value = ScreenState.Content(
                        VirtualCardUi(
                            cards = repository.cards.value,
                            availability = repository.availability.value,
                            interest = interest.interest,
                            flags = repository.flags.value,
                        ),
                    )
                    _message.value = if (interest.alreadyRegistered) {
                        "You're already on the list. We'll let you know when cards open."
                    } else {
                        "You're on the list. We'll let you know when cards open."
                    }
                }
                is AppResult.Failure -> _message.value = result.error.toUserMessage()
                AppResult.Loading -> Unit
            }
        }
    }

    fun consumeMessage() {
        _message.value = null
    }

    /** True when the last failure was a plain connectivity problem. */
    fun offline(): Boolean = !networkMonitor.isCurrentlyOnline()

    /** Convenience for tests and the detail screen. */
    fun card(id: String): VirtualCard? = repository.card(id)
}
