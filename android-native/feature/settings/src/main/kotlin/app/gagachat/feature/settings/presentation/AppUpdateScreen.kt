package app.gagachat.feature.settings.presentation

import android.content.Intent
import android.net.Uri

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.SystemUpdate
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.gagachat.core.data.updates.AppUpdateRepository
import app.gagachat.core.data.updates.GaGaUpdate
import app.gagachat.core.ui.component.GagaDivider
import app.gagachat.core.ui.component.GagaPrimaryButton
import app.gagachat.core.ui.component.GagaScaffold
import app.gagachat.core.ui.component.GagaSecondaryButton
import app.gagachat.core.ui.component.GagaSectionHeader
import app.gagachat.core.ui.component.GagaSettingsRow
import app.gagachat.core.ui.theme.GagaDimens

/**
 * Updates are resolved from the trusted release registry; installation is user-initiated
 * through the Play Store or official download page, not through package-install permission.
 *
 * The screen is reachable from Settings ("App update"), from the About screen,
 * and from the update notification's tap/action, so a user who taps "Update now"
 * lands exactly here.
 */
@Composable
fun AppUpdateScreen(
    onBack: () -> Unit,
    viewModel: AppUpdateViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    GagaScaffold(title = "App update", onBack = onBack) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(vertical = GagaDimens.space8),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = GagaDimens.space16, vertical = GagaDimens.space8),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Outlined.SystemUpdate, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(GagaDimens.space12))
                Column {
                    Text("GaGa Chat", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text(
                        text = "Installed version ${state.installedVersionName.ifBlank { "\u2014" }}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            GagaDivider()

            when (state.phase) {
                UpdatePhase.CHECKING -> InfoBlock(
                    icon = Icons.Outlined.Refresh,
                    title = "Checking for updates\u2026",
                    body = "Looking for the latest version of GaGa Chat.",
                )

                UpdatePhase.UP_TO_DATE -> {
                    InfoBlock(
                        icon = Icons.Filled.CheckCircle,
                        title = "You're up to date",
                        body = "GaGa Chat ${state.installedVersionName} is the latest version.",
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    ActionButton(text = "Check again", icon = Icons.Outlined.Refresh) { viewModel.refresh(true) }
                }

                UpdatePhase.AVAILABLE -> {
                    val update = state.available
                    if (update != null) {
                        InfoBlock(
                            icon = Icons.Outlined.SystemUpdate,
                            title = if (update.required) "Update required" else "Update available",
                            body = if (update.channel == GaGaUpdate.CHANNEL_PLAY) {
                                "GaGa Chat ${update.versionName} is available on Google Play."
                            } else {
                                "GaGa Chat ${update.versionName} is ready to download."
                            },
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        if (update.releaseNotes.isNotBlank()) {
                            GagaSectionHeader(text = "WHAT'S NEW")
                            Text(
                                text = update.releaseNotes,
                                style = MaterialTheme.typography.bodyMedium,
                                modifier = Modifier.padding(horizontal = GagaDimens.space16),
                            )
                        }
                        Spacer(Modifier.height(GagaDimens.space16))
                        Text(
                            text = when {
                                update.channel == GaGaUpdate.CHANNEL_PLAY ->
                                    "Your app store manages installation and updates."
                                update.requiresFreshInstall ->
                                    "This build is signed with a new GaGa certificate, so Android cannot install it over the version you have. Download it, then uninstall GaGa and install the download to finish. Your chats live on GaGa's servers and return when you sign in again; anything stored only on this device (drafts, downloaded media, local settings) will be cleared."
                                else ->
                                    "Download from the official website, then open the completed download and confirm Update in Android. Keep GaGa installed to preserve your local data. If Android blocks installation, allow this browser to install apps when prompted."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (update.requiresFreshInstall)
                                MaterialTheme.colorScheme.error
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = GagaDimens.space16),
                        )
                        Spacer(Modifier.height(GagaDimens.space8))
                        GagaPrimaryButton(
                            text = if (update.channel == GaGaUpdate.CHANNEL_PLAY) {
                                "Open Google Play"
                            } else {
                                "Open official download"
                            },
                            leadingIcon = if (update.channel == GaGaUpdate.CHANNEL_PLAY) {
                                Icons.Outlined.SystemUpdate
                            } else {
                                Icons.Outlined.Download
                            },
                            modifier = Modifier.padding(horizontal = GagaDimens.space16),
                            onClick = {
                                // Destination is chosen by AppUpdateRepository, never by
                                // notification input, and the allow-list lives beside it so
                                // this screen cannot drift out of sync again.
                                if (AppUpdateRepository.isAllowedDestination(update.destination)) {
                                    runCatching {
                                        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(update.destination)))
                                    }
                                }
                            },
                        )
                    }
                }

                UpdatePhase.ERROR -> {
                    InfoBlock(
                        icon = Icons.Filled.Warning,
                        title = "Update check failed",
                        body = state.message ?: "Something went wrong. Please try again.",
                        tint = MaterialTheme.colorScheme.error,
                    )
                    ActionButton(text = "Try again", icon = Icons.Outlined.Refresh) { viewModel.refresh(true) }
                }
            }

            Spacer(Modifier.height(GagaDimens.space16))
            GagaSectionHeader(text = "AUTOMATIC UPDATES")
            GagaSettingsRow(
                title = "Check for updates automatically",
                subtitle = "GaGa notifies you when a new version is available",
                trailing = {
                    Switch(checked = state.autoCheck, onCheckedChange = viewModel::setAutoCheck)
                },
            )
            GagaDivider()
            GagaSettingsRow(
                title = "Check for updates now",
                leadingIcon = Icons.Outlined.Refresh,
                onClick = { viewModel.refresh(true) },
            )
            GagaDivider()
            Spacer(Modifier.height(GagaDimens.space32))
        }
    }
}

@Composable
private fun InfoBlock(
    icon: ImageVector,
    title: String,
    body: String,
    tint: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = GagaDimens.space16, vertical = GagaDimens.space16),
        verticalAlignment = Alignment.Top,
    ) {
        Icon(icon, contentDescription = null, tint = tint)
        Spacer(Modifier.width(GagaDimens.space12))
        Column(verticalArrangement = Arrangement.spacedBy(GagaDimens.space4)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
            Text(body, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

@Composable
private fun ActionButton(text: String, icon: ImageVector, onClick: () -> Unit) {
    GagaSecondaryButton(
        text = text,
        leadingIcon = icon,
        modifier = Modifier.padding(horizontal = GagaDimens.space16),
        onClick = onClick,
    )
}
