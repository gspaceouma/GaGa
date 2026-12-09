package app.gagachat.feature.wallet

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.gagachat.core.common.network.NetworkMonitor
import app.gagachat.core.common.result.AppResult
import app.gagachat.core.data.repository.VirtualCardRepository
import app.gagachat.core.data.repository.WalletRepository
import app.gagachat.core.model.CoinActivity
import app.gagachat.core.model.CoinActivityType
import app.gagachat.core.model.VirtualCard
import app.gagachat.core.model.VirtualCardAvailability
import app.gagachat.core.model.Wallet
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
 * Aggregated, *derived* wallet figures. Every number here is computed from the
 * authoritative server ledger already loaded into [WalletUi.activity]; nothing
 * is invented and no exchange rate is applied.
 */
data class WalletInsights(
    val receivedThisMonth: Long,
    val sentThisMonth: Long,
    val netThisMonth: Long,
    val monthCount: Int,
    val lifetimeCount: Int,
    val largestIncoming: Long,
) {
    val hasData: Boolean get() = monthCount > 0 || lifetimeCount > 0
}

data class WalletUi(
    val wallet: Wallet,
    val activity: List<CoinActivity>,
) {
    val insights: WalletInsights get() = buildInsights(activity)

    private fun buildInsights(entries: List<CoinActivity>): WalletInsights {
        val monthStart = startOfCurrentMonthMillis()
        val month = entries.filter { it.createdAt >= monthStart }
        var received = 0L
        var sent = 0L
        var largest = 0L
        for (entry in month) {
            when (entry.type) {
                CoinActivityType.RECEIVED,
                CoinActivityType.TOPUP,
                CoinActivityType.REWARD,
                CoinActivityType.REFUND,
                -> {
                    received += entry.amount
                    if (entry.amount > largest) largest = entry.amount
                }
                CoinActivityType.SENT,
                CoinActivityType.SPEND,
                -> sent += entry.amount
                else -> Unit
            }
        }
        return WalletInsights(
            receivedThisMonth = received,
            sentThisMonth = sent,
            netThisMonth = received - sent,
            monthCount = month.size,
            lifetimeCount = entries.size,
            largestIncoming = largest,
        )
    }
}

/** First instant of the current month in the device time zone, in epoch millis. */
internal fun startOfCurrentMonthMillis(): Long {
    val zone = java.time.ZoneId.systemDefault()
    return java.time.LocalDate.now(zone)
        .withDayOfMonth(1)
        .atStartOfDay(zone)
        .toInstant()
        .toEpochMilli()
}

/** Coin wallet: balance, top-up, activity (Master Spec §C). */
@HiltViewModel
class WalletViewModel @Inject constructor(
    private val walletRepository: WalletRepository,
    private val virtualCardRepository: VirtualCardRepository,
    private val networkMonitor: NetworkMonitor,
) : ViewModel() {

    private val _state = MutableStateFlow<ScreenState<WalletUi>>(ScreenState.Initial)
    val state: StateFlow<ScreenState<WalletUi>> = _state.asStateFlow()

    private val _topUpMessage = MutableStateFlow<String?>(null)
    val topUpMessage: StateFlow<String?> = _topUpMessage.asStateFlow()

    /** Drives the pull-to-refresh indicator without hiding loaded content. */
    private val _refreshing = MutableStateFlow(false)
    val refreshing: StateFlow<Boolean> = _refreshing.asStateFlow()

    /** True while older activity pages remain to be loaded. */
    val hasMoreActivity: StateFlow<Boolean> = walletRepository.hasMoreActivity

    /** Drives the "load more" footer without blocking the list. */
    private val _loadingMore = MutableStateFlow(false)
    val loadingMore: StateFlow<Boolean> = _loadingMore.asStateFlow()

    /**
     * Cards the user holds, straight from the server projection. The wallet
     * home screen renders these instead of a hard-coded "no cards" block, so a
     * user who actually has a card sees it.
     */
    val cards: StateFlow<List<VirtualCard>> = virtualCardRepository.cards

    /** The server's verdict on whether a card can be issued, plus its reason. */
    val cardAvailability: StateFlow<VirtualCardAvailability> = virtualCardRepository.availability

    /**
     * False until the card state has been read at least once. The Cards section
     * uses this to avoid presenting a fail-closed default as a server answer.
     */
    private val _cardStateLoaded = MutableStateFlow(false)
    val cardStateLoaded: StateFlow<Boolean> = _cardStateLoaded.asStateFlow()

    private var loadJob: Job? = null

    init {
        viewModelScope.launch {
            walletRepository.wallet.collect { wallet ->
                if (wallet == null) {
                    _state.value = ScreenState.Initial
                    _topUpMessage.value = null
                } else {
                    _state.value = ScreenState.Content(
                        WalletUi(wallet = wallet, activity = walletRepository.activity.value),
                    )
                }
            }
        }
        viewModelScope.launch {
            walletRepository.activity.collect { activity ->
                val current = (_state.value as? ScreenState.Content)?.data ?: return@collect
                _state.value = ScreenState.Content(current.copy(activity = activity))
            }
        }
        load()
        loadCards()
    }

    /**
     * Reads the card state. A failure here is deliberately silent: the wallet
     * itself is still usable, and the Cards section falls back to the
     * fail-closed "not available" copy rather than inventing a card.
     */
    private fun loadCards() {
        viewModelScope.launch {
            _cardStateLoaded.value = virtualCardRepository.refresh() is AppResult.Success
        }
    }

    private fun load() {
        loadJob?.cancel()
        loadJob = viewModelScope.launch {
            _topUpMessage.value = null
            val hadContent = _state.value is ScreenState.Content
            if (!hadContent) _state.value = ScreenState.Loading else _refreshing.value = true
            try {
                when (val r = walletRepository.ensureWallet()) {
                    is AppResult.Success -> _state.value = ScreenState.Content(
                        WalletUi(r.data, walletRepository.activity.value),
                    )
                    is AppResult.Failure -> {
                        if (_state.value !is ScreenState.Content) {
                            _state.value = r.error.toScreenStateError(networkMonitor.isCurrentlyOnline())
                        } else {
                            _topUpMessage.value = "Refresh failed. Showing previously loaded data; pull down to try again."
                        }
                    }
                    AppResult.Loading -> Unit
                }
            } finally {
                _refreshing.value = false
            }
        }
    }

    fun refresh() {
        load()
        loadCards()
    }

    /**
     * Appends the next page of older ledger entries. Failures surface as a
     * non-destructive message: already-loaded activity stays on screen.
     */
    fun loadMoreActivity() {
        if (_loadingMore.value || !hasMoreActivity.value) return
        viewModelScope.launch {
            _loadingMore.value = true
            try {
                when (val r = walletRepository.loadMoreActivity()) {
                    is AppResult.Failure -> _topUpMessage.value =
                        "Couldn't load older activity. Pull down to retry."
                    else -> Unit
                }
            } finally {
                _loadingMore.value = false
            }
        }
    }

    /**
     * The "Add" quick action.
     *
     * There is no client-side credit path: coins are only credited by the
     * provider-settlement webhook after a verified payment. So the only honest
     * answer to "add coins" is to say so, rather than open a fake checkout.
     */
    fun requestTopUp() {
        _topUpMessage.value = "Coin funding isn't available yet — top-ups are credited only " +
            "after a verified payment settlement. Use Daily Life → Money Book to record " +
            "personal expenses."
    }

    /** Retained for callers that pass an amount; the amount is ignored by design. */
    fun topUp(@Suppress("UNUSED_PARAMETER") amount: Long) = requestTopUp()

    fun consumeTopUpMessage() { _topUpMessage.value = null }
}
