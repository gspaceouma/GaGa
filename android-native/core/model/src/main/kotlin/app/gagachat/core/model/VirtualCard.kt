package app.gagachat.core.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A virtual debit card, as the client is allowed to see it.
 *
 * **PCI stance:** this model deliberately has no field for a PAN, CVV, expiry
 * *secret* or issuer card id. The issuer holds the sensitive instrument; Gaga
 * stores and returns display metadata only. There is no code path in this app
 * that can obtain a full card number, and none should be added — see
 * `docs/VIRTUAL_CARD.md`.
 *
 * [dailyLimit] is a decimal string because it is a fiat amount: binary floating
 * point cannot represent money exactly and rounding errors in a spend limit are
 * a compliance problem, not a cosmetic one.
 */
@Serializable
data class VirtualCard(
    val id: String,
    val brand: String? = null,
    /** Last four digits only. Never a full PAN. */
    @SerialName("last4") val last4: String? = null,
    @SerialName("exp_month") val expMonth: Int? = null,
    @SerialName("exp_year") val expYear: Int? = null,
    val status: VirtualCardStatus = VirtualCardStatus.PENDING,
    val currency: String? = null,
    @SerialName("daily_limit") val dailyLimit: String? = null,
    @SerialName("created_at") val createdAt: Long = 0L,
) {
    /** `•••• 4242`, or a neutral placeholder when the issuer gave no digits. */
    val maskedNumber: String
        get() = last4?.takeIf { it.length == 4 }?.let { "\u2022\u2022\u2022\u2022 $it" } ?: "\u2022\u2022\u2022\u2022 \u2022\u2022\u2022\u2022"

    /** `09/29`, or `null` when the issuer did not supply an expiry. */
    val expiryLabel: String?
        get() {
            val month = expMonth ?: return null
            val year = expYear ?: return null
            if (month !in 1..12) return null
            return "%02d/%02d".format(month, year % 100)
        }

    /** Human label for the brand, falling back to a neutral name. */
    val brandLabel: String
        get() = brand?.trim()?.takeIf { it.isNotEmpty() }?.let {
            it.replaceFirstChar { c -> c.uppercase() }
        } ?: "Virtual card"

    /** True when the card can be presented as usable right now. */
    val isUsable: Boolean get() = status == VirtualCardStatus.ACTIVE
}

/**
 * Lifecycle of a virtual card. Mirrors the server-side `status` check
 * constraint on `public.virtual_cards`; unknown server values map to
 * [PENDING] rather than crashing the screen.
 */
@Serializable
enum class VirtualCardStatus {
    /** Issuance requested, issuer has not confirmed yet. */
    @SerialName("pending") PENDING,

    /** Issued and usable. */
    @SerialName("active") ACTIVE,

    /** Temporarily blocked (by the user or by risk controls). */
    @SerialName("frozen") FROZEN,

    /** Permanently closed. A new card must be issued. */
    @SerialName("cancelled") CANCELLED,

    /** Issuance failed at the issuer. */
    @SerialName("failed") FAILED,

    /** Any value this build does not recognise. */
    @SerialName("unknown") UNKNOWN;

    /** Short, non-alarming label for chips and list rows. */
    val label: String
        get() = when (this) {
            PENDING -> "Pending"
            ACTIVE -> "Active"
            FROZEN -> "Frozen"
            CANCELLED -> "Cancelled"
            FAILED -> "Failed"
            UNKNOWN -> "Unknown"
        }

    /**
     * True when the state is final and the user cannot get back to [ACTIVE]
     * without a new card being issued.
     */
    val isTerminal: Boolean get() = this == CANCELLED || this == FAILED
}

/**
 * Server-owned feature flags that gate money movement.
 *
 * These are **read from the server**, never hardcoded in the app, because a
 * client constant cannot stop a request the backend would accept. The client
 * mirror in `WalletFeatureFlags` exists only as an offline default and as a
 * guard so the UI does not offer a flow that is known to be off.
 *
 * Defaults are all `false`: an unreachable flag endpoint must fail closed.
 */
@Serializable
data class WalletClientFlags(
    @SerialName("virtual_card") val virtualCard: Boolean = false,
    @SerialName("virtual_card_funding") val virtualCardFunding: Boolean = false,
    @SerialName("coin_top_up") val coinTopUp: Boolean = false,
    @SerialName("real_money_p2p") val realMoneyP2p: Boolean = false,
) {
    companion object {
        /** Fail-closed default used before the server has answered. */
        val DISABLED = WalletClientFlags()
    }
}

/**
 * The signed-in user's place on the virtual-card waitlist.
 *
 * [status] is server-owned and only ever moves forward; the client may create a
 * row with `waiting` and nothing else (enforced by the insert RLS policy).
 */
@Serializable
data class VirtualCardInterest(
    val status: VirtualCardInterestStatus = VirtualCardInterestStatus.WAITING,
    val note: String? = null,
    @SerialName("created_at") val createdAt: Long? = null,
)

@Serializable
enum class VirtualCardInterestStatus {
    @SerialName("waiting") WAITING,
    @SerialName("invited") INVITED,
    @SerialName("declined") DECLINED,
    @SerialName("converted") CONVERTED,
    @SerialName("unknown") UNKNOWN;

    val label: String
        get() = when (this) {
            WAITING -> "On the list"
            INVITED -> "Invited"
            DECLINED -> "Not selected"
            CONVERTED -> "Card issued"
            UNKNOWN -> "On the list"
        }
}

/**
 * Why a card cannot be issued right now. The server sends a stable code; the
 * copy shown to the user comes from the server too, so the client never invents
 * a promise about availability.
 */
@Serializable
data class VirtualCardAvailability(
    /** True when the server says cards can be issued to this user now. */
    val enabled: Boolean = false,
    /** Stable machine code, e.g. `VIRTUAL_CARD_DISABLED`. */
    val reason: String? = null,
    /** Server-authored, user-facing explanation. */
    val message: String? = null,
    /** Where identity verification comes from, when known. */
    @SerialName("kyc_source") val kycSource: String? = null,
) {
    companion object {
        /** Fail-closed default: assume unavailable until the server says otherwise. */
        val UNAVAILABLE = VirtualCardAvailability(
            enabled = false,
            reason = "VIRTUAL_CARD_DISABLED",
            message = "Virtual cards are not available yet. No card is issued and no money moves.",
        )
    }
}

/**
 * Everything the card screen needs from one round trip: whether the programme
 * is open to this user, and the card(s) they already hold.
 */
data class VirtualCardSnapshot(
    val availability: VirtualCardAvailability,
    val cards: List<VirtualCard>,
)

/**
 * Result of asking to be notified about virtual cards.
 *
 * [recorded] is only ever `true` when the server confirmed a row exists. A
 * failed write is surfaced as a failure, never as a cheerful "you're on the
 * list" — see the honesty doctrine in `docs/VIRTUAL_CARD.md`.
 */
data class VirtualCardInterestResult(
    val recorded: Boolean,
    val alreadyRegistered: Boolean = false,
    val interest: VirtualCardInterest? = null,
)
