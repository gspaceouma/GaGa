package app.gagachat.feature.wallet

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument

/** Routes for the Wallet feature (Master Spec §C). */
object WalletRoutes {
    const val WALLET = "wallet"
    const val EXTERNAL = "wallet/external"
    const val SEND = "wallet/send"
    const val ACTIVITY = "wallet/activity"

    /** Virtual card list / status / waitlist. */
    const val CARDS = "wallet/cards"

    /** One card, display metadata only. */
    const val CARD_DETAIL = "wallet/cards/{cardId}"

    /** Argument name shared by [CARD_DETAIL] and [cardDetail]. */
    const val ARG_CARD_ID = "cardId"

    /** Concrete detail route for [cardId]. Card ids are UUIDs, so no escaping. */
    fun cardDetail(cardId: String): String = "wallet/cards/$cardId"
}

/**
 * Registers the Wallet graph. The coin wallet is backed by the LIVE `wallets`
 * table (one row per user) and the `transactions` jsonb ledger, so balance and
 * activity are authoritative on the server and shared across devices.
 *
 * The virtual card routes are read-only: the list screen can request a card or
 * join a waitlist (both server-decided), and the detail screen only renders the
 * display projection. No route in this graph can move money.
 */
fun NavGraphBuilder.walletGraph(navController: NavController) {
    composable(WalletRoutes.WALLET) {
        WalletScreen(
            onExternalWallets = { navController.navigate(WalletRoutes.EXTERNAL) },
            onSendCoins = { navController.navigate(WalletRoutes.SEND) },
            onActivity = { navController.navigate(WalletRoutes.ACTIVITY) },
            onCards = { navController.navigate(WalletRoutes.CARDS) },
            onBack = { navController.popBackStack() },
        )
    }
    composable(WalletRoutes.ACTIVITY) { WalletActivityScreen(onBack = { navController.popBackStack() }) }
    composable(WalletRoutes.EXTERNAL) { ExternalWalletScreen(onBack = { navController.popBackStack() }) }
    composable(WalletRoutes.SEND) {
        SendCoinsScreen(
            onSent = { navController.popBackStack() },
            onBack = { navController.popBackStack() },
        )
    }
    composable(WalletRoutes.CARDS) {
        VirtualCardScreen(
            onBack = { navController.popBackStack() },
            onOpenCard = { cardId -> navController.navigate(WalletRoutes.cardDetail(cardId)) },
        )
    }
    composable(
        route = WalletRoutes.CARD_DETAIL,
        arguments = listOf(navArgument(WalletRoutes.ARG_CARD_ID) { type = NavType.StringType }),
    ) { entry ->
        val cardId = entry.arguments?.getString(WalletRoutes.ARG_CARD_ID).orEmpty()
        VirtualCardDetailScreen(
            cardId = cardId,
            onBack = { navController.popBackStack() },
        )
    }
}
