package app.gagachat.feature.qr

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BrightnessHigh
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.Fullscreen
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.gagachat.core.ui.component.GagaAvatar
import app.gagachat.core.ui.component.GagaPrimaryButton
import app.gagachat.core.ui.component.GagaQrCode
import app.gagachat.core.ui.component.GagaScaffold
import app.gagachat.core.ui.component.GagaSecondaryButton
import app.gagachat.core.ui.share.GagaShare
import app.gagachat.core.ui.state.GagaStateHost
import app.gagachat.core.ui.theme.GagaDimens
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Identity-only QR card. Never show fictitious Wallet/Transfer/Group tabs when
 * those actions would actually scan the same user-profile QR.
 *
 * Scanning a phone screen is sensitive to glare and low brightness, so this
 * screen also offers a "brighten screen" switch and a tap-to-enlarge view that
 * fills the display with a large, high-contrast code.
 */
@Composable
fun MyQrScreen(
    onBack: () -> Unit,
    onShare: (String) -> Unit = {},
    onScan: () -> Unit = {},
    viewModel: MyQrViewModel = hiltViewModel(),
) {
    // The QR payload is a durable identifier for this account: a screenshot of
    // it can be replayed by anyone who obtains it. Block capture while the code
    // is on screen (App Lock does not cover an unlocked device).
    app.gagachat.core.ui.security.SensitiveScreenEffect()
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val snackbar = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()
    var exporting by remember { mutableStateOf(false) }
    var brightScreen by rememberSaveable { mutableStateOf(false) }
    var showFullScreen by rememberSaveable { mutableStateOf(false) }
    val activity = remember(context) { context.findActivity() }

    // Keep the display at full brightness while the user is showing their code
    // (or has flipped the switch), then restore whatever the system had.
    val keepBright = brightScreen || showFullScreen
    DisposableEffect(activity, keepBright) {
        val window = activity?.window
        val previous = window?.attributes?.screenBrightness ?: -1f
        if (window != null && keepBright) {
            window.attributes = window.attributes.apply { screenBrightness = 1f }
        }
        onDispose {
            if (window != null) {
                window.attributes = window.attributes.apply { screenBrightness = previous }
            }
        }
    }

    val saveQr = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("image/png")) { uri ->
        if (uri != null) scope.launch {
            exporting = true
            try {
                val payload = viewModel.qrPayload
                require(payload.isNotBlank())
                withContext(Dispatchers.IO) {
                    checkNotNull(context.contentResolver.openOutputStream(uri)).use {
                        ProfileQrImage.writeWithLogo(context, payload, it)
                    }
                }
                snackbar.showSnackbar("QR image saved")
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { snackbar.showSnackbar("Couldn't save QR image. Try again.") }
            finally { exporting = false }
        }
    }

    fun notify(text: String) { scope.launch { snackbar.showSnackbar(text) } }

    fun copyText(text: String, message: String) {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        if (clipboard == null) {
            notify("Clipboard is unavailable on this device.")
            return
        }
        clipboard.setPrimaryClip(ClipData.newPlainText("GaGa profile", text))
        notify(message)
    }

    fun shareLink(link: String, name: String) {
        val shared = GagaShare.shareProfile(context, name, link)
        if (!shared) notify("No app available for sharing.")
        onShare(link)
    }

    /**
     * Shares the logo-bearing QR card together with the branded copy so the
     * GaGa mark travels with the link. Falls back to a text share if the image
     * cannot be produced.
     */
    fun shareProfileCard(link: String, name: String) {
        exporting = true
        scope.launch {
            try {
                val uri = ProfileQrImage.shareUri(context, link)
                val shared = GagaShare.shareProfileImage(context, name, link, uri)
                if (!shared) notify("No app available for sharing.")
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                shareLink(link, name)
            } finally {
                exporting = false
            }
        }
    }

    GagaScaffold(title = "My QR Code", onBack = onBack, snackbarHostState = snackbar,
        actions = { IconButton(onClick = viewModel::refresh) { Icon(Icons.Outlined.Refresh, "Refresh profile") } }) { padding ->
        GagaStateHost(
            state = state,
            modifier = Modifier.fillMaxSize().padding(padding),
            onRetry = viewModel::refresh,
            emptyIcon = Icons.Outlined.QrCode2,
            emptyTitle = "Sign in to share your profile",
            emptyDescription = "Your QR code becomes available after signing in.",
        ) { ui ->
            val name = ui.user?.displayLabel ?: "GaGa User"
            val username = ui.user?.username
            Column(
                modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                    .padding(horizontal = GagaDimens.space16, vertical = GagaDimens.space12),
                verticalArrangement = Arrangement.spacedBy(GagaDimens.space16),
            ) {
                Text(
                    "Let friends scan this code to find your GaGa profile.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(22.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(GagaDimens.space20),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        GagaAvatar(imageUrl = ui.user?.avatar, name = name, size = 72.dp)
                        Text(name, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                        if (!username.isNullOrBlank()) {
                            Text("@$username", style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                            TextButton(onClick = { copyText("@$username", "Username copied") }) {
                                Icon(Icons.Outlined.ContentCopy, contentDescription = null,
                                    modifier = Modifier.size(16.dp))
                                Spacer(Modifier.size(6.dp))
                                Text("Copy username")
                            }
                        }
                        ui.profileError?.let {
                            Text(it, color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall)
                        }
                        // Keep a high contrast quiet zone around the QR for cameras.
                        BoxWithConstraints(
                            modifier = Modifier.fillMaxWidth().clickable { showFullScreen = true },
                            contentAlignment = Alignment.Center,
                        ) {
                            GagaQrCode(
                                content = ui.qrPayload,
                                size = minOf(240.dp, maxWidth),
                                contentDescription = "Your GaGa QR code. Double tap to enlarge.",
                            )
                        }
                        Text(
                            "Tap the code to enlarge it for scanning",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                        TextButton(onClick = { showFullScreen = true }) {
                            Icon(Icons.Outlined.Fullscreen, contentDescription = null,
                                modifier = Modifier.size(18.dp))
                            Spacer(Modifier.size(6.dp))
                            Text("Show full screen")
                        }
                    }
                }

                // Low-light scanning: lift the panel to maximum brightness.
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(Icons.Outlined.BrightnessHigh, contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary)
                        Column(Modifier.weight(1f).padding(start = 12.dp)) {
                            Text("Brighten screen", style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold)
                            Text(
                                "Makes your code easier to scan in low light",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Switch(checked = brightScreen, onCheckedChange = { brightScreen = it })
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(GagaDimens.space8)) {
                    GagaPrimaryButton(
                        text = if (exporting) "Preparing share card..." else "Share Profile",
                        enabled = !exporting,
                        onClick = { shareProfileCard(ui.qrPayload, name) },
                        leadingIcon = Icons.Outlined.Share,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    GagaSecondaryButton(
                        text = "Copy Link",
                        onClick = { copyText(ui.qrPayload, "Profile link copied") },
                        leadingIcon = Icons.Outlined.ContentCopy,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                GagaSecondaryButton(
                    text = if (exporting) "Preparing QR image..." else "Share QR Image",
                    enabled = !exporting,
                    leadingIcon = Icons.Outlined.Share,
                    modifier = Modifier.fillMaxWidth(),
                    onClick = {
                        exporting = true
                        scope.launch {
                            try {
                                val payload = ui.qrPayload
                                val uri = ProfileQrImage.shareUri(context, payload)
                                if (viewModel.qrPayload == payload) {
                                    val intent = Intent(Intent.ACTION_SEND).apply {
                                        type = "image/png"
                                        putExtra(Intent.EXTRA_STREAM, uri)
                                        putExtra(Intent.EXTRA_TEXT, GagaShare.profileShareText(name, payload))
                                        clipData = ClipData.newRawUri("GaGa profile QR", uri)
                                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                                    }
                                    context.startActivity(Intent.createChooser(intent, QrShare.shareTitle(name)))
                                }
                            } catch (cancelled: CancellationException) { throw cancelled }
                            catch (_: Exception) { snackbar.showSnackbar("Couldn't share QR image. Try again.") }
                            finally { exporting = false }
                        }
                    },
                )
                GagaSecondaryButton(text = "Save QR Image", enabled = !exporting,
                    leadingIcon = Icons.Outlined.Download, modifier = Modifier.fillMaxWidth(),
                    onClick = { saveQr.launch(QrShare.fileName(username ?: name)) })
                GagaSecondaryButton(
                    text = "Scan Friend's QR",
                    onClick = onScan,
                    leadingIcon = Icons.Outlined.QrCodeScanner,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.PersonAdd, contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "Scanning a profile never automatically sends a friend request, joins a group, or transfers money.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(start = 12.dp),
                    )
                }
            }

            if (showFullScreen) {
                FullScreenQrDialog(
                    payload = ui.qrPayload,
                    name = name,
                    username = username,
                    onDismiss = { showFullScreen = false },
                )
            }
        }
    }
}

/**
 * A white, full-bleed code sized to the display. White is deliberate: it is the
 * highest-contrast background for a camera and avoids dark-mode QR failures.
 */
@Composable
private fun FullScreenQrDialog(
    payload: String,
    name: String,
    username: String?,
    onDismiss: () -> Unit,
) {
    val configuration = LocalConfiguration.current
    val codeSize = minOf((configuration.screenWidthDp - 48).dp, 420.dp)
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false, dismissOnClickOutside = true),
    ) {
        Box(
            modifier = Modifier.fillMaxSize().background(Color.White).padding(24.dp),
        ) {
            IconButton(
                onClick = onDismiss,
                modifier = Modifier.align(Alignment.TopEnd),
            ) {
                Icon(Icons.Outlined.Close, contentDescription = "Close", tint = Color.Black)
            }
            Column(
                modifier = Modifier.fillMaxSize(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Text(
                    name,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color.Black,
                    textAlign = TextAlign.Center,
                )
                if (!username.isNullOrBlank()) {
                    Text(
                        "@$username",
                        style = MaterialTheme.typography.bodyLarge,
                        color = Color.DarkGray,
                        textAlign = TextAlign.Center,
                    )
                }
                Spacer(Modifier.height(24.dp))
                GagaQrCode(
                    content = payload,
                    size = codeSize,
                    contentDescription = "Full screen GaGa QR code for $name",
                )
                Spacer(Modifier.height(24.dp))
                Text(
                    "Scan to add $name on GaGa",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Color.DarkGray,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/** Walks the context chain to the hosting Activity (for window brightness). */
private fun Context.findActivity(): Activity? {
    var current: Context = this
    while (current is ContextWrapper) {
        if (current is Activity) return current
        current = current.baseContext
    }
    return null
}
