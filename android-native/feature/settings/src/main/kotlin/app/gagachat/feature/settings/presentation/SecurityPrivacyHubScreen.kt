package app.gagachat.feature.settings.presentation

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AccountCircle
import androidx.compose.material.icons.outlined.Devices
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Security
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import app.gagachat.core.ui.component.GagaDivider
import app.gagachat.core.ui.component.GagaScaffold
import app.gagachat.core.ui.component.GagaSectionHeader
import app.gagachat.core.ui.component.GagaSettingsRow
import app.gagachat.core.ui.i18n.LocalGagaStrings
import app.gagachat.core.ui.theme.GagaDimens

/**
 * Premium entry point for the Security & Privacy primary destination.
 * Each row routes to an existing settings screen; this hub contains no
 * simulated controls or locally fabricated security status.
 */
@Composable
fun SecurityPrivacyHubScreen(
    onBack: () -> Unit,
    onOpenSecurity: () -> Unit,
    onOpenPrivacy: () -> Unit,
    onOpenBlocked: () -> Unit,
    onOpenTrust: () -> Unit,
    onOpenDevices: () -> Unit,
    onOpenSettings: () -> Unit,
) {
    GagaScaffold(title = "Security & Privacy", onBack = onBack) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(bottom = GagaDimens.space32),
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = GagaDimens.space16, vertical = GagaDimens.space12),
                shape = MaterialTheme.shapes.extraLarge,
                color = MaterialTheme.colorScheme.primaryContainer,
            ) {
                Row(
                    modifier = Modifier.padding(GagaDimens.space16),
                    horizontalArrangement = Arrangement.spacedBy(GagaDimens.space12),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Shield,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(32.dp),
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(GagaDimens.space4)) {
                        Text(
                            LocalGagaStrings.current.securityHubHeroTitle,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Text(
                            LocalGagaStrings.current.securityHubHeroSubtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }
            }
            GagaSectionHeader("ACCOUNT PROTECTION")
            GagaSettingsRow(
                title = "Account security",
                subtitle = "App lock, password and active sessions",
                leadingIcon = Icons.Outlined.Security,
                onClick = onOpenSecurity,
            )
            GagaDivider()
            GagaSettingsRow(
                title = "Device management",
                subtitle = "Review trusted devices and device sessions",
                leadingIcon = Icons.Outlined.Devices,
                onClick = onOpenDevices,
            )

            GagaSectionHeader("PRIVACY CONTROLS")
            GagaSettingsRow(
                title = "Privacy settings",
                subtitle = "Read receipts, last seen and profile visibility",
                leadingIcon = Icons.Outlined.Lock,
                onClick = onOpenPrivacy,
            )
            GagaDivider()
            GagaSettingsRow(
                title = "Blocked accounts",
                subtitle = "Manage people you have blocked",
                leadingIcon = Icons.Outlined.AccountCircle,
                onClick = onOpenBlocked,
            )
            GagaDivider()
            GagaSettingsRow(
                title = "Anti-spam and trust",
                subtitle = "Scam warnings, reporting and abuse controls",
                leadingIcon = Icons.Outlined.Shield,
                onClick = onOpenTrust,
            )

            GagaSectionHeader("MORE")
            GagaSettingsRow(
                title = "All settings and profile",
                subtitle = "Account, appearance, notifications, language and support",
                leadingIcon = Icons.Outlined.Settings,
                onClick = onOpenSettings,
            )
        }
    }
}
