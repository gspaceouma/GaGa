package app.gagachat.core.data.repository

import app.gagachat.core.common.di.ApplicationScope
import app.gagachat.core.common.di.DispatcherProvider
import app.gagachat.core.common.result.AppError
import app.gagachat.core.common.result.AppResult
import app.gagachat.core.model.VirtualCard
import app.gagachat.core.model.VirtualCardAvailability
import app.gagachat.core.model.VirtualCardInterest
import app.gagachat.core.model.VirtualCardInterestResult
import app.gagachat.core.model.VirtualCardSnapshot
import app.gagachat.core.model.WalletClientFlags
import app.gagachat.core.network.dto.toDomain
import app.gagachat.core.network.error.ErrorMapper
import app.gagachat.core.network.rest.SupabaseRestApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Virtual debit card: read-only display state plus the two write intents a
 * client is allowed to express (request a card, join the waitlist).
 *
 * Nothing here can move money or mint a card. Issuance is decided by the
 * `virtual-card` Edge Function from server-side flags and KYC, and the card
 * record itself is written by that function as `service_role`. The client only
 * ever reads a fixed projection of display metadata, so there is no code path
 * that can obtain a PAN or CVV.
 *
 * Every state defaults to the fail-closed value (`flags` all off, availability
 * unavailable) so an unreachable backend can never make the UI offer a card
 * that does not exist.
 */
interface VirtualCardRepository {

    /** Server-owned money flags. All `false` until the server answers. */
    val flags: StateFlow<WalletClientFlags>

    /** Cards the caller already holds (display metadata only). */
    val cards: StateFlow<List<VirtualCard>>

    /** Whether the programme is open to this user, and why not when it is not. */
    val availability: StateFlow<VirtualCardAvailability>

    /** The caller's waitlist row, when they joined it. */
    val interest: StateFlow<VirtualCardInterest?>

    /** True while a refresh or a request is in flight. */
    val busy: StateFlow<Boolean>

    /** Reloads flags, cards and waitlist state. */
    suspend fun refresh(): AppResult<Unit>

    /**
     * Asks the server for a card. Returns the snapshot the server produced,
     * including a refusal: a refusal is a successful round trip with
     * `availability.enabled == false`, not an error.
     */
    suspend fun requestCard(): AppResult<VirtualCardSnapshot>

    /** Joins the waitlist. Succeeds only when the server confirmed the row. */
    suspend fun joinWaitlist(note: String? = null): AppResult<VirtualCardInterestResult>

    /** Looks up a held card by id, or `null` when it is not (or no longer) there. */
    fun card(id: String): VirtualCard?
}

@Singleton
class DefaultVirtualCardRepository @Inject constructor(
    private val restApi: SupabaseRestApi,
    private val authRepository: AuthRepository,
    private val dispatchers: DispatcherProvider,
    @ApplicationScope private val applicationScope: CoroutineScope,
) : VirtualCardRepository {

    private val _flags = MutableStateFlow(WalletClientFlags.DISABLED)
    override val flags: StateFlow<WalletClientFlags> = _flags.asStateFlow()

    private val _cards = MutableStateFlow<List<VirtualCard>>(emptyList())
    override val cards: StateFlow<List<VirtualCard>> = _cards.asStateFlow()

    private val _availability = MutableStateFlow(VirtualCardAvailability.UNAVAILABLE)
    override val availability: StateFlow<VirtualCardAvailability> = _availability.asStateFlow()

    private val _interest = MutableStateFlow<VirtualCardInterest?>(null)
    override val interest: StateFlow<VirtualCardInterest?> = _interest.asStateFlow()

    private val _busy = MutableStateFlow(false)
    override val busy: StateFlow<Boolean> = _busy.asStateFlow()

    @Volatile private var accountEpoch = 0L

    init {
        // A different account must never inherit the previous account's card,
        // waitlist note or flags.
        applicationScope.launch(start = CoroutineStart.UNDISPATCHED) {
            authRepository.sessionFlow.map { it?.userId }.distinctUntilChanged().collect {
                accountEpoch += 1
                _flags.value = WalletClientFlags.DISABLED
                _cards.value = emptyList()
                _availability.value = VirtualCardAvailability.UNAVAILABLE
                _interest.value = null
                _busy.value = false
            }
        }
    }

    private val currentUserId: String
        get() = authRepository.sessionFlow.value?.userId.orEmpty()

    override fun card(id: String): VirtualCard? = _cards.value.firstOrNull { it.id == id }

    override suspend fun refresh(): AppResult<Unit> = withContext(dispatchers.io) {
        val me = currentUserId
        if (me.isBlank()) return@withContext AppResult.Failure(AppError.Unauthorized("Not signed in"))
        val epoch = accountEpoch
        _busy.value = true
        try {
            val flags = restApi.getWalletClientFlags().toDomain()
            // Cards are only meaningful when the programme exists; reading them
            // anyway keeps the screen correct if the flag is flipped off while a
            // card is still held.
            val cards = restApi.getVirtualCards(me).map { it.toDomain() }
            val interest = restApi.getCardInterest(me)?.toDomain()
            if (currentUserId != me || epoch != accountEpoch) {
                throw CancellationException("Virtual card account changed")
            }
            _flags.value = flags
            _cards.value = cards
            _interest.value = interest
            _availability.value = availabilityFor(flags, cards)
            AppResult.Success(Unit)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            AppResult.Failure(ErrorMapper.map(t))
        } finally {
            _busy.value = false
        }
    }

    override suspend fun requestCard(): AppResult<VirtualCardSnapshot> = withContext(dispatchers.io) {
        val me = currentUserId
        if (me.isBlank()) return@withContext AppResult.Failure(AppError.Unauthorized("Not signed in"))
        val epoch = accountEpoch
        _busy.value = true
        try {
            val snapshot = restApi.requestVirtualCard(me)
            if (currentUserId != me || epoch != accountEpoch) {
                throw CancellationException("Virtual card account changed")
            }
            _cards.value = snapshot.cards
            _availability.value = snapshot.availability
            AppResult.Success(snapshot)
        } catch (t: Throwable) {
            if (t is CancellationException) throw t
            AppResult.Failure(ErrorMapper.map(t))
        } finally {
            _busy.value = false
        }
    }

    override suspend fun joinWaitlist(note: String?): AppResult<VirtualCardInterestResult> =
        withContext(dispatchers.io) {
            val me = currentUserId
            if (me.isBlank()) return@withContext AppResult.Failure(AppError.Unauthorized("Not signed in"))
            val epoch = accountEpoch
            _busy.value = true
            try {
                val response = restApi.registerCardInterest(me, note)
                if (currentUserId != me || epoch != accountEpoch) {
                    throw CancellationException("Virtual card account changed")
                }
                // The function only sets `recorded` after the write committed. If
                // it somehow answered without confirming, treat that as a failure
                // rather than telling the user they are on a list they are not on.
                if (!response.recorded) {
                    return@withContext AppResult.Failure(
                        AppError.Server(503, "We could not save your request. Please try again."),
                    )
                }
                val interest = response.toDomain()
                _interest.value = interest
                AppResult.Success(
                    VirtualCardInterestResult(
                        recorded = true,
                        alreadyRegistered = response.alreadyRegistered,
                        interest = interest,
                    ),
                )
            } catch (t: Throwable) {
                if (t is CancellationException) throw t
                AppResult.Failure(ErrorMapper.map(t))
            } finally {
                _busy.value = false
            }
        }

    /**
     * Derives the availability banner from flags and held cards.
     *
     * A user who already holds a card sees it regardless of the programme flag;
     * the flag gates *new* issuance, not an existing instrument.
     */
    private fun availabilityFor(
        flags: WalletClientFlags,
        cards: List<VirtualCard>,
    ): VirtualCardAvailability = when {
        cards.isNotEmpty() -> VirtualCardAvailability(enabled = true)
        flags.virtualCard -> VirtualCardAvailability(enabled = true)
        else -> VirtualCardAvailability.UNAVAILABLE
    }
}
