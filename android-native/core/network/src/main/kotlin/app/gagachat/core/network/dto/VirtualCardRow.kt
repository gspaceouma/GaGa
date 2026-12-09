package app.gagachat.core.network.dto

import app.gagachat.core.model.VirtualCard
import app.gagachat.core.model.VirtualCardAvailability
import app.gagachat.core.model.VirtualCardSnapshot
import app.gagachat.core.model.VirtualCardInterest
import app.gagachat.core.model.VirtualCardInterestStatus
import app.gagachat.core.model.VirtualCardStatus
import app.gagachat.core.model.WalletClientFlags
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.jsonPrimitive

/**
 * Row DTOs for the virtual-card read paths.
 *
 * Every field here is **display metadata**. There is intentionally no `pan`,
 * `cvv`, `card_number` or `issuer_card_id` property: the server-side
 * projections (`virtual_cards_for_me()`, `wallet_client_flags()`) do not expose
 * them, and adding them here would be a PCI regression, not a feature.
 *
 * `numeric` columns (the daily limit) arrive from PostgREST either as a JSON
 * number or as a quoted string depending on version and precision, so they are
 * decoded as [JsonElement] and normalised through [jsonPrimitive].
 */

/** One row of `rpc/virtual_cards_for_me()`. */
@Serializable
data class VirtualCardRow(
    val id: String,
    val brand: String? = null,
    val last4: String? = null,
    @SerialName("exp_month") val expMonth: Int? = null,
    @SerialName("exp_year") val expYear: Int? = null,
    val status: String? = null,
    val currency: String? = null,
    @SerialName("daily_limit") val dailyLimit: JsonElement? = null,
    @SerialName("created_at")
    @Serializable(with = EpochMillisSerializer::class)
    val createdAt: Long? = null,
)

/** Response of `rpc/wallet_client_flags()`: four booleans, nothing else. */
@Serializable
data class WalletClientFlagsRow(
    @SerialName("virtual_card") val virtualCard: Boolean = false,
    @SerialName("virtual_card_funding") val virtualCardFunding: Boolean = false,
    @SerialName("coin_top_up") val coinTopUp: Boolean = false,
    @SerialName("real_money_p2p") val realMoneyP2p: Boolean = false,
)

/** A row of `public.virtual_card_interest` (select/insert own only). */
@Serializable
data class VirtualCardInterestRow(
    val status: String? = null,
    val note: String? = null,
    @SerialName("created_at")
    @Serializable(with = EpochMillisSerializer::class)
    val createdAt: Long? = null,
)

/**
 * Body returned by `POST /functions/v1/virtual-card/interest`.
 *
 * The Edge Function only reports `recorded = true` after the row was written,
 * so the client can trust it as confirmation rather than optimism.
 */
@Serializable
data class VirtualCardInterestResponse(
    val recorded: Boolean = false,
    @SerialName("already_registered") val alreadyRegistered: Boolean = false,
    val status: String? = null,
    val note: String? = null,
    @SerialName("created_at")
    @Serializable(with = EpochMillisSerializer::class)
    val createdAt: Long? = null,
)

/**
 * 200 body of `POST /functions/v1/virtual-card`.
 *
 * The same shape is used for "here is your card" and "you cannot have one yet",
 * because both are legitimate answers rather than errors. `available` is the
 * discriminator, and [reason]/[message] are only meaningful when it is false.
 */
@Serializable
data class VirtualCardResponse(
    val available: Boolean = false,
    val card: VirtualCardRow? = null,
    val reason: String? = null,
    val message: String? = null,
    @SerialName("kyc_source") val kycSource: String? = null,
)

/**
 * Body of a `virtual-card` Edge Function refusal. The server owns the copy, so
 * the app never has to guess whether a card is "coming soon" or blocked.
 */
@Serializable
data class VirtualCardRefusal(
    val error: String? = null,
    val available: Boolean = false,
    val reason: String? = null,
    val message: String? = null,
    @SerialName("kyc_source") val kycSource: String? = null,
)

fun VirtualCardRow.toDomain(): VirtualCard = VirtualCard(
    id = id,
    brand = brand,
    last4 = last4,
    expMonth = expMonth,
    expYear = expYear,
    status = virtualCardStatusFromWire(status),
    currency = currency,
    // Keep the exact decimal string the server sent; never round-trip money
    // through Double.
    dailyLimit = dailyLimit?.jsonPrimitive?.content?.takeIf { it != "null" },
    createdAt = createdAt ?: 0L,
)

fun WalletClientFlagsRow.toDomain(): WalletClientFlags = WalletClientFlags(
    virtualCard = virtualCard,
    virtualCardFunding = virtualCardFunding,
    coinTopUp = coinTopUp,
    realMoneyP2p = realMoneyP2p,
)

fun VirtualCardInterestRow.toDomain(): VirtualCardInterest = VirtualCardInterest(
    status = virtualCardInterestStatusFromWire(status),
    note = note,
    createdAt = createdAt,
)

fun VirtualCardInterestResponse.toDomain(): VirtualCardInterest = VirtualCardInterest(
    status = virtualCardInterestStatusFromWire(status),
    note = note,
    createdAt = createdAt,
)

/** Unknown wire values degrade to a safe enum member instead of throwing. */
internal fun virtualCardStatusFromWire(raw: String?): VirtualCardStatus =
    when (raw?.trim()?.lowercase()) {
        "pending" -> VirtualCardStatus.PENDING
        "active" -> VirtualCardStatus.ACTIVE
        "frozen" -> VirtualCardStatus.FROZEN
        "cancelled", "canceled" -> VirtualCardStatus.CANCELLED
        "failed" -> VirtualCardStatus.FAILED
        else -> VirtualCardStatus.UNKNOWN
    }

internal fun virtualCardInterestStatusFromWire(raw: String?): VirtualCardInterestStatus =
    when (raw?.trim()?.lowercase()) {
        "waiting" -> VirtualCardInterestStatus.WAITING
        "invited" -> VirtualCardInterestStatus.INVITED
        "declined" -> VirtualCardInterestStatus.DECLINED
        "converted" -> VirtualCardInterestStatus.CONVERTED
        else -> VirtualCardInterestStatus.UNKNOWN
    }
