package app.gagachat.feature.home.presentation

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.outlined.Logout
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.outlined.AutoAwesome
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.outlined.Campaign
import androidx.compose.material.icons.outlined.CardGiftcard
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.People
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.automirrored.outlined.TrendingUp
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.gagachat.core.ui.component.GagaAvatar
import app.gagachat.core.ui.component.GagaDivider
import app.gagachat.core.ui.component.GagaScaffold
import app.gagachat.core.ui.component.GagaSectionHeader
import app.gagachat.core.ui.component.GagaSettingsRow
import app.gagachat.core.ui.theme.GagaDimens
import app.gagachat.core.ui.theme.GagaTheme

/** Per-row icon accents, read from the shared accent ramp (see GagaTheme.accents). */
/**
 * Resolves the installed app's version name from the package manager so the
 * footer always reflects the real build (the home feature module does not own
 * the app's BuildConfig).
 */
private fun appVersionLabel(context: Context): String =
    runCatching {
        context.packageManager.getPackageInfo(context.packageName, 0).versionName
    }.getOrNull()?.takeIf { it.isNotBlank() } ?: "\u2014"

/**
 * The "More" menu (reference screenshots 174121 / 174131 / 174138). It is now
 * reached exclusively from the Profile screen. It groups the app's secondary
 * surfaces into COMMUNICATION, DISCOVER, WALLET & REWARDS, ACCOUNT, SETTINGS
 * and ABOUT sections. Every row is a navigation callback so the menu owns no
 * business logic of its own beyond sign-out.
 */
@Composable
fun MoreRoute(
    onOpenProfile: () -> Unit,
    onOpenConversations: () -> Unit,
    onOpenCalls: () -> Unit,
    onOpenContacts: () -> Unit,
    onOpenAddFriends: () -> Unit,
    onOpenPeople: () -> Unit,
    onOpenWallet: () -> Unit,
    onOpenMyQr: () -> Unit,
    onOpenBlocked: () -> Unit,
    onOpenSettings: () -> Unit,
    onOpenNotifications: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenSearch: () -> Unit,
    onOpenHelp: () -> Unit,
    onBack: () -> Unit = {},
    viewModel: MoreViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val accents = GagaTheme.accents
    val context = LocalContext.current
    val appVersion = remember(context) { appVersionLabel(context) }

    GagaScaffold(title = "More", onBack = onBack) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState()),
        ) {
            ProfileCard(
                name = state.displayName.ifBlank { "Your profile" },
                username = state.username,
                avatarUrl = state.avatarUrl,
                onClick = onOpenProfile,
            )
            GagaDivider()

            GagaSectionHeader("COMMUNICATION")
            MenuRow("Chats", "Your conversations", Icons.AutoMirrored.Outlined.Chat, accents.brand, onOpenConversations)
            MenuRow("Calls", "Voice & video call history", Icons.Filled.Call, accents.ocean, onOpenCalls)
            MenuRow("Contacts", "People you can message", Icons.Outlined.People, accents.plum, onOpenContacts)
            MenuRow("Add Friends", "Find and invite people", Icons.Outlined.PersonAdd, accents.sky, onOpenAddFriends)
            MenuRow("Broadcast Lists", "Send messages to multiple contacts", Icons.Outlined.Campaign, accents.plum, onOpenContacts)
            MenuRow("GaGa AI", "Your AI assistant for chats & ideas", Icons.Outlined.AutoAwesome, accents.violet, onOpenConversations)

            GagaSectionHeader("DISCOVER")
            MenuRow("Search", "Find people, groups, and messages", Icons.Outlined.Search, accents.ocean, onOpenSearch)
            MenuRow("Sent Requests", "Pending friend requests", Icons.AutoMirrored.Filled.Send, accents.sky, onOpenPeople)
            MenuRow("Blocked Users", "Manage blocked accounts", Icons.Filled.Block, accents.rose, onOpenBlocked)

            GagaSectionHeader("WALLET & REWARDS")
            MenuRow("My Wallet", "Coins, top-up and activity", Icons.Outlined.AccountBalanceWallet, accents.brand, onOpenWallet)
            MenuRow("Gaga Rewards", "Earn free Gaga Coins", Icons.Outlined.CardGiftcard, accents.tangerine, onOpenWallet)
            MenuRow("Staking", "Earn interest in your wallet", Icons.AutoMirrored.Outlined.TrendingUp, accents.gold, onOpenWallet)
            MenuRow("Premium", "Manage your subscription", Icons.Outlined.WorkspacePremium, accents.amber, onOpenWallet)

            GagaSectionHeader("ACCOUNT")
            MenuRow("Profile", "Edit your profile", Icons.Outlined.Person, accents.ocean, onOpenProfile)
            MenuRow("My QR Code", "Share and scan", Icons.Outlined.QrCode2, accents.violet, onOpenMyQr)
            MenuRow("Notifications", "Notification preferences", Icons.Outlined.Notifications, accents.tangerine, onOpenNotifications)
            MenuRow("Security", "Privacy, login, and app lock", Icons.Outlined.Security, accents.brand, onOpenPrivacy)
            MenuRow("Saved Messages", "Your bookmarked chats", Icons.Filled.Bookmark, accents.ocean, onOpenConversations)

            GagaSectionHeader("SETTINGS")
            MenuRow("All Settings", "Theme, language, privacy, data & more", Icons.Outlined.Settings, accents.slate, onOpenSettings)

            GagaSectionHeader("ABOUT")
            MenuRow("About GaGa", "Version $appVersion", Icons.Outlined.Info, accents.ocean, onOpenHelp)
            MenuRow("Help Center", "FAQs and support", Icons.Outlined.Info, accents.brand, onOpenHelp)
            MenuRow("Privacy Policy", "How we protect your data", Icons.Outlined.Info, accents.gold, onOpenHelp)
            MenuRow("Terms of Service", "User agreement", Icons.Outlined.Info, accents.tangerine, onOpenHelp)

            Spacer(Modifier.height(GagaDimens.space16))
            Button(
                onClick = viewModel::signOut,
                colors = ButtonDefaults.buttonColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = GagaDimens.space16)
                    .heightIn(min = 52.dp),
            ) {
                Icon(
                    Icons.AutoMirrored.Outlined.Logout,
                    contentDescription = null,
                    modifier = Modifier.size(GagaDimens.iconMedium),
                )
                Spacer(Modifier.width(GagaDimens.space8))
                Text(text = "Log Out", style = MaterialTheme.typography.labelLarge)
            }
            Spacer(Modifier.height(GagaDimens.space12))
            Text(
                text = "GaGa v$appVersion \u2022 Built with care",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(GagaDimens.space48))
        }
    }
}

@Composable
private fun ProfileCard(
    name: String,
    username: String?,
    avatarUrl: String?,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = GagaDimens.space16, vertical = GagaDimens.space16),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GagaAvatar(imageUrl = avatarUrl, name = name, size = GagaDimens.avatarLarge)
        Spacer(Modifier.width(GagaDimens.space16))
        Column(modifier = Modifier.weight(1f)) {
            Text(text = name, style = MaterialTheme.typography.titleMedium)
            Text(
                text = username?.let { "@$it" } ?: "Tap to view profile",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Icon(
            imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun MenuRow(
    title: String,
    subtitle: String,
    icon: ImageVector,
    tint: Color,
    onClick: () -> Unit,
) {
    GagaSettingsRow(
        title = title,
        subtitle = subtitle,
        leadingIcon = icon,
        leadingIconTint = tint,
        onClick = onClick,
        trailing = {
            Icon(
                imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
    )
}
