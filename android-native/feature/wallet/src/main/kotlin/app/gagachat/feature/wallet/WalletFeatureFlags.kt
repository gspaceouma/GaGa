package app.gagachat.feature.wallet

/**
 * Client-side mirror of the server feature flags that gate money movement.
 *
 * These constants are **not** the source of truth. The server re-checks every
 * flag before it acts, and the client values exist only so the UI can avoid
 * offering a flow that the backend would refuse anyway. Flipping a constant
 * here to `true` does not enable anything: the corresponding flag must be on
 * in the backend, and the backend must still answer the request.
 *
 * Keep these in sync with the virtual-card migration under `supabase/migrations`, which
 * seeds `virtual_card` and `virtual_card_funding` as `false`.
 */
object WalletFeatureFlags {

    /**
     * Whether a virtual debit card programme is live for this build.
     *
     * Off until an issuing partner is contracted, KYC is wired end to end and
     * the card programme has passed compliance review. See
     * `docs/VIRTUAL_CARD.md`.
     */
    const val VIRTUAL_CARD: Boolean = false

    /**
     * Whether a user may move money onto a virtual card. Gated separately from
     * [VIRTUAL_CARD] because issuing a card and funding it are distinct
     * regulated activities with distinct approvals.
     */
    const val VIRTUAL_CARD_FUNDING: Boolean = false

    /**
     * Whether coin top-ups can be purchased in-app. Off until a payment
     * provider is connected and settlement is verified server-side.
     */
    const val COIN_TOP_UP: Boolean = false
}
