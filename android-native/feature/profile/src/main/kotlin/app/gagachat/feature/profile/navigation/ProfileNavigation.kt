package app.gagachat.feature.profile.navigation

import androidx.navigation.NavController
import androidx.navigation.NavGraphBuilder
import androidx.navigation.NavType
import androidx.navigation.compose.composable
import androidx.navigation.navArgument
import app.gagachat.feature.profile.presentation.ProfileRoute

object ProfileRoutes {
    const val ARG_USER_ID = "userId"
    const val PROFILE = "profile?$ARG_USER_ID={$ARG_USER_ID}"

    fun profile(userId: String? = null): String =
        if (userId.isNullOrBlank()) "profile" else "profile?$ARG_USER_ID=$userId"
}

/**
 * The signed-in user's own profile, promoted to a primary destination ("Me").
 * It renders the same [ProfileRoute] as [ProfileRoutes.PROFILE] but always
 * without a back arrow and with a distinct route so the bottom bar can stay
 * visible here while remaining hidden on other people's profiles.
 */
object MeRoutes {
    const val ME = "me"
}

fun NavGraphBuilder.meScreen(
    navController: NavController,
    onOpenConversation: (String) -> Unit,
    onStartCall: (String, Boolean) -> Unit,
    onEditProfile: () -> Unit = {},
    onOpenPrivacy: () -> Unit = {},
    onShare: (String) -> Unit = {},
    onOpenMyQr: () -> Unit = {},
    onOpenSavedMessages: () -> Unit = {},
    onOpenWallet: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenBlocked: () -> Unit = {},
    onOpenLanguage: () -> Unit = {},
    onOpenStorage: () -> Unit = {},
    onOpenHelp: () -> Unit = {},
    onOpenAbout: () -> Unit = {},
) {
    composable(route = MeRoutes.ME) {
        ProfileRoute(
            onNavigateBack = {},
            showBack = false,
            onOpenConversation = onOpenConversation,
            onStartCall = onStartCall,
            onEditProfile = onEditProfile,
            onOpenPrivacy = onOpenPrivacy,
            onShare = onShare,
            onOpenMyQr = onOpenMyQr,
            onOpenSavedMessages = onOpenSavedMessages,
            onOpenWallet = onOpenWallet,
            onOpenSettings = onOpenSettings,
            onOpenBlocked = onOpenBlocked,
            onOpenLanguage = onOpenLanguage,
            onOpenStorage = onOpenStorage,
            onOpenHelp = onOpenHelp,
            onOpenAbout = onOpenAbout,
        )
    }
}

fun NavGraphBuilder.profileScreen(
    navController: NavController,
    onOpenConversation: (String) -> Unit,
    onStartCall: (String, Boolean) -> Unit,
    onEditProfile: () -> Unit = {},
    onOpenPrivacy: () -> Unit = {},
    onShare: (String) -> Unit = {},
    onOpenMyQr: () -> Unit = {},
    onOpenSavedMessages: () -> Unit = {},
    onOpenWallet: () -> Unit = {},
    onOpenSecurity: () -> Unit = {},
    onOpenSettings: () -> Unit = {},
    onOpenBlocked: () -> Unit = {},
    onOpenLanguage: () -> Unit = {},
    onOpenStorage: () -> Unit = {},
    onOpenHelp: () -> Unit = {},
    onOpenAbout: () -> Unit = {},
) {
    composable(
        route = ProfileRoutes.PROFILE,
        arguments = listOf(
            navArgument(ProfileRoutes.ARG_USER_ID) {
                type = NavType.StringType
                nullable = true
                defaultValue = null
            },
        ),
    ) {
        ProfileRoute(
            onNavigateBack = { navController.popBackStack() },
            // Any pushed profile (own profile opened from Settings, or another
            // person's profile) must offer a way back; only a cold-start deep
            // link with nothing behind it renders without the back arrow.
            showBack = navController.previousBackStackEntry != null,
            onOpenConversation = onOpenConversation,
            onStartCall = onStartCall,
            onEditProfile = onEditProfile,
            onOpenPrivacy = onOpenPrivacy,
            onShare = onShare,
            onOpenMyQr = onOpenMyQr,
            onOpenSavedMessages = onOpenSavedMessages,
            onOpenWallet = onOpenWallet,
            onOpenSecurity = onOpenSecurity,
            onOpenSettings = onOpenSettings,
            onOpenBlocked = onOpenBlocked,
            onOpenLanguage = onOpenLanguage,
            onOpenStorage = onOpenStorage,
            onOpenHelp = onOpenHelp,
            onOpenAbout = onOpenAbout,
        )
    }
}
