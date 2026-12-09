package app.gagachat.feature.wallet

import app.gagachat.core.model.CoinActivity
import app.gagachat.core.model.CoinActivityType

/**
 * The activity filters offered by both the wallet home screen and the full
 * activity screen.
 *
 * This used to be duplicated as raw strings in both screens, which meant the
 * two lists could drift apart and neither could be unit tested. It is now one
 * enum that owns both the chip label and the predicate, so "what does Sent
 * mean" is answered in exactly one place.
 */
enum class WalletActivityFilter(val label: String) {

    /** Every ledger entry. */
    ALL("All"),

    /** Money leaving the wallet: peer transfers and spends. */
    SENT("Sent"),

    /** Money arriving: transfers in, top-ups, rewards and refunds. */
    RECEIVED("Received");

    /** True when [entry] belongs to this filter. */
    fun matches(entry: CoinActivity): Boolean = when (this) {
        ALL -> true
        SENT -> entry.type in OUTGOING
        RECEIVED -> entry.type in INCOMING
    }

    companion object {
        /** Chip order, left to right. */
        val options: List<WalletActivityFilter> = entries

        /** Round-trips a saved label back to its enum, defaulting to [ALL]. */
        fun fromLabel(label: String?): WalletActivityFilter =
            options.firstOrNull { it.label.equals(label?.trim(), ignoreCase = true) } ?: ALL

        private val OUTGOING = setOf(CoinActivityType.SENT, CoinActivityType.SPEND)

        private val INCOMING = setOf(
            CoinActivityType.RECEIVED,
            CoinActivityType.TOPUP,
            CoinActivityType.REWARD,
            CoinActivityType.REFUND,
        )
    }
}

/**
 * Applies [filter] and a free-text [query] to [activities].
 *
 * The query is matched against the same text the row renders (title, amount,
 * note, counterparty, id) so search always agrees with what the user can see.
 * A blank query is not a filter.
 */
fun filterActivities(
    activities: List<CoinActivity>,
    filter: WalletActivityFilter = WalletActivityFilter.ALL,
    query: String = "",
): List<CoinActivity> {
    val needle = query.trim()
    return activities.filter { entry ->
        filter.matches(entry) &&
            (needle.isEmpty() || entry.searchableText().contains(needle, ignoreCase = true))
    }
}

/**
 * Everything a search should match for [entry]: the visible title plus the
 * fields that are shown in the row's detail line or receipt.
 */
fun CoinActivity.searchableText(): String = buildString {
    append(activityTitle(this@searchableText))
    append(' ')
    append(amount)
    append(' ')
    append(id)
    if (!note.isNullOrBlank()) {
        append(' ')
        append(note)
    }
    if (!counterpartyName.isNullOrBlank()) {
        append(' ')
        append(counterpartyName)
    }
    if (!counterpartyId.isNullOrBlank()) {
        append(' ')
        append(counterpartyId)
    }
}

/**
 * The human title of a ledger row.
 *
 * The ledger only carries a counterparty id; when the profile lookup resolved a
 * human label we show it, otherwise we keep the neutral label rather than
 * inventing a name.
 */
fun activityTitle(entry: CoinActivity): String {
    val who = entry.counterpartyName?.takeIf { it.isNotBlank() }
    return when (entry.type) {
        CoinActivityType.SENT -> who?.let { "Sent to $it" } ?: "Sent coins"
        CoinActivityType.RECEIVED -> who?.let { "Received from $it" } ?: "Received coins"
        CoinActivityType.SPEND -> "Coin purchase"
        CoinActivityType.TOPUP -> "Coin top-up"
        CoinActivityType.REWARD -> "Reward"
        CoinActivityType.REFUND -> "Refund"
        CoinActivityType.CONVERT -> "Conversion"
        CoinActivityType.ADJUST -> "Adjustment"
    }
}

/** True when the row increases the balance. */
fun CoinActivity.isIncoming(): Boolean = type in setOf(
    CoinActivityType.RECEIVED,
    CoinActivityType.TOPUP,
    CoinActivityType.REWARD,
    CoinActivityType.REFUND,
)

/** True when the row decreases the balance. */
fun CoinActivity.isOutgoing(): Boolean = type in setOf(
    CoinActivityType.SENT,
    CoinActivityType.SPEND,
)
