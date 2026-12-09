package app.gagachat.feature.wallet

import app.gagachat.core.model.VirtualCardAvailability
import app.gagachat.core.model.WalletClientFlags
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * The client mirror of the server's money flags.
 *
 * These constants are **not** the security boundary — `public.wallet_feature_flags`
 * is, and it is `revoke all` for clients. The mirror exists so the UI does not
 * offer a flow that is known to be off, and so an unreachable backend fails
 * closed instead of optimistically showing a card programme that does not exist.
 *
 * The rule this test enforces: every mirror value must be `false`, and it must
 * agree with [WalletClientFlags]'s defaults. If someone flips a constant to
 * `true` to "test the UI", this fails — because the server would still refuse,
 * and the app would be lying to the user.
 *
 * The server side of the same rule is checked by
 * `android-native/ci/test_wallet_flag_parity.py`, which reads the SQL migration
 * and asserts the seeded defaults match these constants.
 */
class WalletFeatureFlagsTest {

    @Test
    fun everyMirrorFlagIsOff() {
        assertFalse("VIRTUAL_CARD must stay off until a card programme is approved", WalletFeatureFlags.VIRTUAL_CARD)
        assertFalse(
            "VIRTUAL_CARD_FUNDING is a separate regulated activity",
            WalletFeatureFlags.VIRTUAL_CARD_FUNDING,
        )
        assertFalse("COIN_TOP_UP must stay off until settlement is verified", WalletFeatureFlags.COIN_TOP_UP)
    }

    @Test
    fun mirrorMatchesTheFailClosedClientFlags() {
        val defaults = WalletClientFlags()
        assertEquals(WalletFeatureFlags.VIRTUAL_CARD, defaults.virtualCard)
        assertEquals(WalletFeatureFlags.VIRTUAL_CARD_FUNDING, defaults.virtualCardFunding)
        assertEquals(WalletFeatureFlags.COIN_TOP_UP, defaults.coinTopUp)
        // There is no mirror constant for real-money P2P yet; it must still be off.
        assertFalse(defaults.realMoneyP2p)
    }

    @Test
    fun disabledIsTheSameAsConstructingWithNoArguments() {
        assertEquals(WalletClientFlags(), WalletClientFlags.DISABLED)
        assertFalse(WalletClientFlags.DISABLED.virtualCard)
        assertFalse(WalletClientFlags.DISABLED.virtualCardFunding)
        assertFalse(WalletClientFlags.DISABLED.coinTopUp)
        assertFalse(WalletClientFlags.DISABLED.realMoneyP2p)
    }

    @Test
    fun unavailableAvailabilityFailsClosedWithAnExplanation() {
        val unavailable = VirtualCardAvailability.UNAVAILABLE
        assertFalse(unavailable.enabled)
        // A reason code is required so the client can branch on it rather than
        // matching on English prose.
        assertEquals("VIRTUAL_CARD_DISABLED", unavailable.reason)
        // And a message is required so the screen never renders a blank promise.
        assertNotNull(unavailable.message)
        assertTrue(unavailable.message!!.isNotBlank())
    }

    @Test
    fun flagsAreImmutableValuesNotMutableState() {
        // A copy can change for a test, but the shared default cannot.
        val enabled = WalletClientFlags.DISABLED.copy(virtualCard = true)
        assertTrue(enabled.virtualCard)
        assertFalse(WalletClientFlags.DISABLED.virtualCard)
    }
}
