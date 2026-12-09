package app.gagachat.feature.profile.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRowScope
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.outlined.AccountBalanceWallet
import androidx.compose.material.icons.filled.Block
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.outlined.CameraAlt
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.outlined.Link
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.QrCode2
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Verified
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.outlined.WorkspacePremium
import androidx.compose.material3.Icon
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.gagachat.core.model.User
import app.gagachat.core.ui.i18n.LocalGagaStrings
import app.gagachat.core.ui.component.GagaAvatar
import app.gagachat.core.ui.component.MessengerQuickCircle
import app.gagachat.core.ui.component.GagaDivider
import app.gagachat.core.ui.component.GagaErrorState
import app.gagachat.core.ui.component.GagaLoading
import app.gagachat.core.ui.component.GagaScaffold
import app.gagachat.core.ui.share.GagaShare
import app.gagachat.core.ui.component.GagaSectionHeader
import app.gagachat.core.ui.component.GagaSettingsRow
import app.gagachat.core.ui.theme.GagaTheme
import app.gagachat.core.ui.theme.GagaGoldFill
import app.gagachat.core.ui.theme.GagaOnGold
import app.gagachat.core.ui.theme.GagaDimens
import app.gagachat.core.ui.theme.MessengerTokens
import app.gagachat.core.ui.theme.MediaLabelScrim
import app.gagachat.core.ui.theme.GagaBrand
import app.gagachat.core.ui.theme.GagaBrandDeep
import app.gagachat.core.ui.theme.GagaBrandContainer
import app.gagachat.core.ui.util.TimeFormat
import android.graphics.Bitmap
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.widget.MediaController
import android.widget.VideoView
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import coil.compose.SubcomposeAsyncImage
import android.content.Context
import android.graphics.Matrix
import android.graphics.SurfaceTexture
import android.media.MediaPlayer
import android.view.Surface
import android.view.TextureView
import androidx.compose.material.icons.automirrored.filled.VolumeOff
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.key
import androidx.compose.ui.graphics.painter.ColorPainter
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** Warm gold used for the avatar ring + PRO badge (reference 173846). */
private val ProfileGold = GagaGoldFill

/** A cover tapped for full-screen viewing, tagged with whether it is a video. */
private data class CoverViewer(val url: String, val isVideo: Boolean)

// Coloured leading icons for the Personal Hub / Account rows (reference 173846).
// Hues come from the shared accent ramp so "QR = violet", "wallet = amber",
// "settings = slate" stay identical to More and Settings.

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfileRoute(
    onNavigateBack: () -> Unit,
    showBack: Boolean = false,
    onOpenConversation: (conversationId: String) -> Unit,
    onStartCall: (conversationId: String, isVideo: Boolean) -> Unit,
    onEditProfile: () -> Unit = {},
    onOpenPrivacy: () -> Unit = {},
    onShare: (String) -> Unit = {},
    // Personal Hub (self profile only).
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
    viewModel: ProfileViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current

    LaunchedEffect(state.errorMessage) {
        state.errorMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.consumeError()
        }
    }

    LaunchedEffect(state.coverUploadError) {
        state.coverUploadError?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.consumeCoverError()
        }
    }

    // Real cover pickers: the photo chip opens the image-only system picker and
    // the video chip the video-only one. Both hand the Uri to the ViewModel, which
    // uploads to Storage and persists `users.cover_image`.
    val coverPhotoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri -> uri?.let(viewModel::onCoverPhotoPicked) }
    val coverVideoPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri -> uri?.let(viewModel::onCoverVideoPicked) }
    // Full-screen media viewers: the cover (photo or looping video) and the avatar.
    var coverViewer by remember { mutableStateOf<CoverViewer?>(null) }
    var avatarViewerUrl by remember { mutableStateOf<String?>(null) }

    GagaScaffold(
        title = if (state.isSelf) "Me" else "Profile",
        // Me is a top-level tab; showing Back here misleads navigation.
        onBack = if (state.isSelf && !showBack) null else onNavigateBack,
        snackbarHostState = snackbarHostState,
        actions = {
            // The Me tab IS the account hub now (the old "More" menu was removed),
            // so a single Settings shortcut is all that belongs here.
            if (state.isSelf) {
                IconButton(onClick = onOpenSettings) {
                    Icon(Icons.Outlined.Settings, contentDescription = "Settings")
                }
            }
        },
    ) { padding ->
        val user = state.user
        if (state.isLoading && user == null) {
            GagaLoading(modifier = Modifier.padding(padding))
            return@GagaScaffold
        }
        // No cached profile and the load failed: say so and offer a retry rather
        // than rendering a header with a blank name.
        if (user == null && state.errorMessage != null) {
            GagaErrorState(
                title = "Couldn't load this profile",
                modifier = Modifier.padding(padding),
                description = state.errorMessage,
                onRetry = viewModel::retry,
            )
            return@GagaScaffold
        }
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState()),
        ) {
            ProfileHeader(
                user = user,
                isSelf = state.isSelf,
                isUploadingCover = state.isUploadingCover,
                coverUploadProgress = state.coverUploadProgress,
                onPickCoverPhoto = {
                    coverPhotoPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                    )
                },
                onPickCoverVideo = {
                    coverVideoPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.VideoOnly),
                    )
                },
                onOpenCover = { url, isVideo -> coverViewer = CoverViewer(url, isVideo) },
                onOpenAvatar = { url -> avatarViewerUrl = url },
                onEditPhoto = onEditProfile,
            )

            Spacer(Modifier.height(GagaDimens.space16))

            // Action buttons -------------------------------------------------
            ProfileActionGroup {
                if (state.isSelf) {
                    ProfileActionButton(
                        icon = Icons.Outlined.Edit,
                        label = "Edit Profile",
                        primary = true,
                        onClick = onEditProfile,
                        modifier = Modifier.weight(1f),
                    )
                    ProfileActionButton(
                        icon = Icons.Outlined.Lock,
                        label = "Privacy",
                        gradientIndex = 1,
                        onClick = onOpenPrivacy,
                        modifier = Modifier.weight(1f),
                    )
                    ProfileActionButton(
                        icon = Icons.Outlined.Share,
                        label = "Share",
                        gradientIndex = 2,
                        onClick = {
                            // Canonical deep-linkable URL (matches DeepLinkRouter
                            // and the QR payload). Falls back to the username
                            // only when the id is somehow unavailable.
                            val link = GagaShare.profileLink(user?.id)
                            if (link != null) {
                                GagaShare.shareProfile(context, user?.displayLabel, link)
                                onShare(link)
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                } else {
                    ProfileActionButton(
                        icon = Icons.AutoMirrored.Outlined.Chat,
                        label = "Message",
                        primary = true,
                        onClick = { viewModel.openChat(onOpenConversation) },
                        modifier = Modifier.weight(1f),
                    )
                    ProfileActionButton(
                        icon = Icons.Filled.Call,
                        label = "Call",
                        gradientIndex = 1,
                        onClick = { viewModel.startCall(false, onStartCall) },
                        modifier = Modifier.weight(1f),
                    )
                    ProfileActionButton(
                        icon = Icons.Filled.Videocam,
                        label = "Video",
                        gradientIndex = 2,
                        onClick = { viewModel.startCall(true, onStartCall) },
                        modifier = Modifier.weight(1f),
                    )
                    ProfileActionButton(
                        icon = Icons.Outlined.Share,
                        label = "Share",
                        gradientIndex = 3,
                        onClick = {
                            val link = GagaShare.profileLink(user?.id)
                            if (link != null) {
                                GagaShare.shareProfile(context, user?.displayLabel, link)
                                onShare(link)
                            }
                        },
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            // Stats card (Friends / Followers / Following) -------------------
            Spacer(Modifier.height(GagaDimens.space16))
            ProfileStatsCard(
                friendsCount = state.friendsCount,
                followersCount = state.followersCount,
                followingCount = state.followingCount,
            )

            // Profile completeness (self only) -------------------------------
            if (state.isSelf) {
                Spacer(Modifier.height(GagaDimens.space20))
                CompletenessCard(percent = state.completeness, privacy = state.privacy, onPrivacy = onOpenSettings)
            }

            // Contact info ---------------------------------------------------
            // Email/phone are the signed-in user's own PII and must never be
            // rendered on someone else's profile. For other users we show only
            // public, non-sensitive identity facts.
            Spacer(Modifier.height(GagaDimens.space16))
            GagaDivider()
            GagaSectionHeader("Contact info")
            if (state.isSelf) {
                GagaSettingsRow(title = "Email", subtitle = user?.email ?: "Not added")
                GagaDivider()
                GagaSettingsRow(title = "Phone", subtitle = user?.phone ?: "Not added")
            } else {
                GagaSettingsRow(
                    title = "Username",
                    subtitle = user?.username?.takeIf { it.isNotBlank() }?.let { "@$it" } ?: "Not set",
                )
            }
            if (!state.isSelf) user?.lastSeen?.let {
                GagaDivider()
                GagaSettingsRow(title = "Last seen", subtitle = TimeFormat.lastSeen(it))
            }

            // "Me" hub (self only). Per the agreed navigation (Chats · People ·
            // Calls · Me), the old standalone "More" screen is gone and the Me
            // tab is the single account hub. Settings owns the full preference
            // tree, so Me only surfaces the essentials — QR, Saved Messages,
            // Settings and Support — instead of duplicating every settings row.
            // Each destination has a distinct icon colour and a soft matching tile.
            if (state.isSelf) {
                Spacer(Modifier.height(GagaDimens.space8))
                GagaDivider()
                GagaSectionHeader("MY ACCOUNT")
                GagaSettingsRow(
                    title = "My QR Code",
                    subtitle = "Let others add you instantly",
                    leadingIcon = Icons.Outlined.QrCode2,
                    leadingIconTint = GagaTheme.accents.violet,
                    leadingIconContainerColor = GagaTheme.accents.violet.copy(alpha = 0.14f),
                    trailing = { ChevronRight() },
                    onClick = onOpenMyQr,
                )
                GagaDivider()
                ProfileWalletCard(
                    title = LocalGagaStrings.current.profileWalletTitle,
                    subtitle = LocalGagaStrings.current.profileWalletSubtitle,
                    actionLabel = LocalGagaStrings.current.profileWalletAction,
                    contentDescription = LocalGagaStrings.current.profileWalletActionDescription,
                    onClick = onOpenWallet,
                )
                GagaDivider()
                GagaSettingsRow(
                    title = "Security",
                    subtitle = "Passkeys, sessions and app lock",
                    leadingIcon = Icons.Filled.Security,
                    leadingIconTint = GagaTheme.accents.rose,
                    leadingIconContainerColor = GagaTheme.accents.rose.copy(alpha = 0.14f),
                    trailing = { ChevronRight() },
                    onClick = onOpenSecurity,
                )
                GagaDivider()
                GagaSettingsRow(
                    title = "Saved Messages",
                    subtitle = "Your private notes and bookmarks",
                    leadingIcon = Icons.Filled.Bookmark,
                    leadingIconTint = GagaTheme.accents.ocean,
                    leadingIconContainerColor = GagaTheme.accents.ocean.copy(alpha = 0.14f),
                    trailing = { ChevronRight() },
                    onClick = onOpenSavedMessages,
                )
                GagaDivider()
                GagaSettingsRow(
                    title = "Settings",
                    subtitle = "Privacy, security, notifications, data & more",
                    leadingIcon = Icons.Outlined.Settings,
                    leadingIconTint = GagaTheme.accents.slate,
                    leadingIconContainerColor = GagaTheme.accents.slate.copy(alpha = 0.14f),
                    trailing = { ChevronRight() },
                    onClick = onOpenSettings,
                )
                GagaDivider()

                GagaSectionHeader("SUPPORT")
                GagaSettingsRow(
                    title = "Help & Support",
                    subtitle = "FAQs, guides and contact",
                    leadingIcon = Icons.AutoMirrored.Outlined.HelpOutline,
                    leadingIconTint = GagaTheme.accents.brand,
                    leadingIconContainerColor = GagaTheme.accents.brand.copy(alpha = 0.14f),
                    trailing = { ChevronRight() },
                    onClick = onOpenHelp,
                )
                GagaDivider()
                GagaSettingsRow(
                    title = "About GaGa",
                    leadingIcon = Icons.Outlined.Info,
                    leadingIconTint = GagaTheme.accents.violet,
                    leadingIconContainerColor = GagaTheme.accents.violet.copy(alpha = 0.14f),
                    trailing = { ChevronRight() },
                    onClick = onOpenAbout,
                )
                GagaDivider()
            }
            Spacer(Modifier.height(GagaDimens.space48))
        }

        // Full-screen media viewers (opened by tapping the cover or the avatar).
        coverViewer?.let { viewer ->
            if (viewer.isVideo) {
                CoverVideoDialog(url = viewer.url, onDismiss = { coverViewer = null })
            } else {
                FullScreenPhotoDialog(url = viewer.url, onDismiss = { coverViewer = null })
            }
        }
        avatarViewerUrl?.let { url ->
            FullScreenPhotoDialog(url = url, onDismiss = { avatarViewerUrl = null })
        }
    }
}

/** Cover banner + overlapping avatar + name/handle + stats row. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfileHeader(
    user: User?,
    isSelf: Boolean,
    isUploadingCover: Boolean,
    coverUploadProgress: Int,
    onPickCoverPhoto: () -> Unit,
    onPickCoverVideo: () -> Unit,
    onOpenCover: (url: String, isVideo: Boolean) -> Unit,
    onOpenAvatar: (String) -> Unit,
    onEditPhoto: () -> Unit,
) {
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    val hasCover = !user?.coverImage.isNullOrBlank() || !user?.coverVideo.isNullOrBlank()
    val coverHeight = if (hasCover) 144.dp else 96.dp
    Box(modifier = Modifier.fillMaxWidth().height(coverHeight)) {
        // Cover banner: renders the user's cover media (photo or video) when set,
        // otherwise the brand mint fallback.
        CoverBanner(
            coverImage = user?.coverImage,
            coverVideo = user?.coverVideo,
            onOpen = onOpenCover,
            height = coverHeight,
        )

        if (isUploadingCover) {
            // Upload progress overlay so a slow cover upload is never ambiguous.
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(coverHeight)
                    .background(MediaLabelScrim),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    CircularProgressIndicator(
                        color = Color.White,
                        progress = { coverUploadProgress / 100f },
                    )
                    Spacer(Modifier.height(GagaDimens.space8))
                    Text(
                        text = "Uploading $coverUploadProgress%",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color.White,
                    )
                }
            }
        }

        if (isSelf && !isUploadingCover) {
            var coverMenu by remember { mutableStateOf(false) }
            Box(Modifier.align(Alignment.TopEnd).padding(8.dp)) {
                IconButton(onClick = { coverMenu = true }, modifier = Modifier.size(48.dp)) {
                    Box(Modifier.size(32.dp).clip(CircleShape).background(MediaLabelScrim), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.CameraAlt, "Change cover", tint = Color.White, modifier = Modifier.size(18.dp))
                    }
                }
                DropdownMenu(expanded = coverMenu, onDismissRequest = { coverMenu = false }) {
                    DropdownMenuItem(text = { Text("Cover photo") }, onClick = { coverMenu = false; onPickCoverPhoto() })
                    DropdownMenuItem(text = { Text("Cover video") }, onClick = { coverMenu = false; onPickCoverVideo() })
                }
            }
        }

        // Avatar ring is gold only when the account has the verified premium entitlement.
        Box(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .offset(y = 40.dp),
        ) {
            val avatarUrl = user?.avatar?.takeIf { it.isNotBlank() }
            Box(
                modifier = Modifier
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(3.dp)
                    .clip(CircleShape)
                    .border(width = 3.dp,
                        color = if (user?.isPremium == true) ProfileGold else MaterialTheme.colorScheme.outlineVariant,
                        shape = CircleShape)
                    .padding(2.dp)
                    .then(
                        if (avatarUrl != null) {
                            Modifier.clickable { onOpenAvatar(avatarUrl) }
                        } else {
                            Modifier
                        },
                    ),
            ) {
                GagaAvatar(
                    imageUrl = user?.avatar,
                    name = user?.displayLabel,
                    size = 88.dp,
                    status = user?.status,
                    showStatus = false,
                )
            }
            if (isSelf) {
                IconButton(onClick = onEditPhoto, modifier = Modifier.align(Alignment.BottomEnd).size(48.dp)) {
                    Box(Modifier.size(32.dp).clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .border(2.dp, MaterialTheme.colorScheme.surface, CircleShape), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.CameraAlt, "Change photo", tint = MaterialTheme.colorScheme.onPrimary, modifier = Modifier.size(16.dp))
                    }
                }
            } else if (user?.isVerified == true) {
                Box(
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .border(width = 2.dp, color = MaterialTheme.colorScheme.surface, shape = CircleShape),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        Icons.Filled.Check,
                        contentDescription = "Verified",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(16.dp),
                    )
                }
            }
        }
    }

    Spacer(Modifier.height(48.dp))
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = GagaDimens.space24),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        // Name + trust badges. A FlowRow lets a long display name claim the full
        // width (wrapping to two lines) and pushes the verified/premium badges to
        // their own centred line, instead of squeezing and truncating the identity.
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(GagaDimens.space6, Alignment.CenterHorizontally),
            verticalArrangement = Arrangement.spacedBy(GagaDimens.space4, Alignment.CenterVertically),
        ) {
            Text(
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
                text = user?.displayLabel ?: "GaGa User",
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            if (user?.isVerified == true) {
                Icon(
                    Icons.Filled.Verified,
                    contentDescription = "Verified",
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(GagaDimens.iconMedium),
                )
            }
            if (user?.isPremium == true) {
                ProBadge()
            }
        }
        user?.username?.takeIf { it.isNotBlank() }?.let { username ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
                Text("@$username", maxLines = 2, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                    style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.weight(1f, fill = false))
                IconButton(onClick = {
                    clipboard.setText(AnnotatedString(username))
                    android.widget.Toast.makeText(context, "Username copied", android.widget.Toast.LENGTH_SHORT).show()
                }, modifier = Modifier.size(48.dp)) {
                    Icon(Icons.Outlined.ContentCopy, "Copy username", modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                }
            }
        }
        user?.statusMessage?.takeIf { it.isNotBlank() }?.let { status ->
            androidx.compose.material3.Surface(color = MaterialTheme.colorScheme.secondaryContainer, shape = RoundedCornerShape(12.dp)) {
                Text(status, modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                    color = MaterialTheme.colorScheme.onSecondaryContainer, style = MaterialTheme.typography.labelLarge,
                    textAlign = TextAlign.Center)
            }
        }
        user?.bio?.takeIf { it.isNotBlank() && it != user?.statusMessage }?.let { bio ->
            Spacer(Modifier.height(10.dp))
            Text(bio, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        user?.website?.takeIf { it.isNotBlank() }?.let { site ->
            Spacer(Modifier.height(GagaDimens.space4))
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier
                .heightIn(min = 48.dp).clip(RoundedCornerShape(10.dp)).clickable(role = Role.Button, onClickLabel = "Open website") {
                    val candidate = if (site.contains("://")) site else "https://$site"
                    val uri = Uri.parse(candidate)
                    val opened = uri.scheme in listOf("https", "http") && !uri.host.isNullOrBlank() &&
                        runCatching { context.startActivity(android.content.Intent(android.content.Intent.ACTION_VIEW, uri)) }.isSuccess
                    if (!opened) android.widget.Toast.makeText(context, "Website could not be opened", android.widget.Toast.LENGTH_SHORT).show()
                }.padding(horizontal = 8.dp)) {
                Icon(
                    Icons.Outlined.Link,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(GagaDimens.iconSmall),
                )
                Spacer(Modifier.width(GagaDimens.space4))
                Text(
                    text = site.removePrefix("https://").removePrefix("http://").trimEnd('/'),
                    modifier = Modifier.weight(1f, fill = false),
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium,
                )
            }
        }
    }
}

/**
 * Distinct white rounded card holding the Friends / Followers / Following
 * counters (reference 173846). Sits below the action-button row.
 */
@Composable
private fun ProfileStatsCard(
    friendsCount: Int,
    followersCount: Int,
    followingCount: Int,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = GagaDimens.space16)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surface)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, RoundedCornerShape(16.dp))
            .padding(vertical = GagaDimens.space16),
        horizontalArrangement = Arrangement.SpaceEvenly,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatColumn(friendsCount, "Friends", Modifier.weight(1f))
        StatColumn(followersCount, "Followers", Modifier.weight(1f))
        StatColumn(followingCount, "Following", Modifier.weight(1f))
    }
}

@Composable
private fun StatColumn(value: Int, label: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier.padding(horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            text = value.toString(),
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = label,
            textAlign = TextAlign.Center,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** Shared by the actual profile and screenshot tests. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ProfileActionGroup(content: @Composable FlowRowScope.() -> Unit) {
    val large = maxOf(LocalDensity.current.fontScale, MaterialTheme.typography.labelMedium.fontSize.value / 12f) > 1.4f
    FlowRow(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        maxItemsInEachRow = if (large) 1 else 3,
        content = content,
    )
}

/**
 * Messenger-style circular action used in the profile's action row.
 *
 * The circle carries the gradient and the label sits underneath it, matching the
 * quick-action rail in the chat composer. The whole column is the click target
 * so the label stays tappable and the semantics tree keeps a single node.
 */
@Composable
internal fun ProfileActionButton(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    primary: Boolean = false,
    gradientIndex: Int = 0,
) {
    Column(
        modifier = modifier
            .heightIn(min = 84.dp)
            .clip(RoundedCornerShape(MessengerTokens.cardRadiusDp.dp))
            .clickable(role = Role.Button, onClickLabel = label, onClick = onClick)
            .padding(horizontal = 4.dp, vertical = GagaDimens.space8),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        MessengerQuickCircle(
            icon = icon,
            contentDescription = label,
            gradientIndex = if (primary) 0 else gradientIndex,
            onClick = onClick,
            size = 52.dp,
        )
        Spacer(Modifier.height(GagaDimens.space8))
        Text(
            text = label,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun CoverChip(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.surface)
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = GagaDimens.space12, vertical = GagaDimens.space4),
        contentAlignment = Alignment.Center,
    ) {
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
    }
}

/** True when a cover URL points at a video object (by file extension). */
private fun looksLikeVideo(url: String): Boolean {
    val path = url.substringBefore('?').lowercase()
    return path.endsWith(".mp4") || path.endsWith(".mov") || path.endsWith(".m4v") ||
        path.endsWith(".webm") || path.endsWith(".3gp") || path.endsWith(".mkv")
}

/**
 * Renders the profile cover: a continuously-looping, muted video (with an
 * instant poster frame), a photo via Coil, or the brand mint fallback when
 * nothing is set. Tapping either opens it full-screen.
 */
@Composable
private fun CoverBanner(
    coverImage: String?,
    coverVideo: String?,
    onOpen: (url: String, isVideo: Boolean) -> Unit,
    height: androidx.compose.ui.unit.Dp,
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(height)
            .clipToBounds()
            .testTag("profile-cover")
            .background(Brush.verticalGradient(listOf(MaterialTheme.colorScheme.primaryContainer, MaterialTheme.colorScheme.surfaceContainerHigh))),
    ) {
        // A dedicated cover *video* always wins; otherwise fall back to the photo.
        // We also tolerate legacy rows where a video URL was previously written
        // into `cover_image` (before the columns were split).
        val video = coverVideo?.takeIf { it.isNotBlank() }
            ?: coverImage?.takeIf { it.isNotBlank() && looksLikeVideo(it) }
        val photo = coverImage?.takeIf { it.isNotBlank() && !looksLikeVideo(it) }
        when {
            video != null -> key(video) {
                CoverVideoPlayer(url = video, onClick = { onOpen(video, true) })
            }
            photo != null -> Box(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable { onOpen(photo, false) },
            ) {
                AsyncImage(
                    model = photo,
                    contentDescription = "Profile cover",
                    contentScale = ContentScale.Crop,
                    placeholder = ColorPainter(MaterialTheme.colorScheme.primaryContainer),
                    error = ColorPainter(MaterialTheme.colorScheme.primaryContainer),
                    modifier = Modifier.fillMaxSize(),
                )
            }
        }
    }
}

/**
 * Inline cover video: a muted, continuously-looping player that starts as soon
 * as its surface is ready and pauses with the host lifecycle so it never keeps
 * decoding in the background. The first frame is shown immediately as a poster
 * so the banner is never blank while the player prepares.
 */
@Composable
private fun CoverVideoPlayer(url: String, onClick: () -> Unit) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val poster by produceState<Bitmap?>(initialValue = null, url) {
        value = withContext(Dispatchers.IO) { extractVideoFrame(context, url) }
    }
    val holder = remember { CoverVideoHolder() }
    DisposableEffect(lifecycleOwner, url) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> holder.resume()
                Lifecycle.Event.ON_STOP -> holder.pause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        // The host is usually already STARTED by the time this composes, so the
        // observer would never receive ON_START — kick playback off right away.
        if (lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) {
            holder.resume()
        }
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            holder.release()
        }
    }
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        poster?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = { ctx -> TextureView(ctx).apply { holder.attach(ctx, this, url) } },
        )
        // The looping cover is silent by design; make that explicit and hint that
        // tapping opens it with sound + controls.
        Box(
            modifier = Modifier
                .align(Alignment.BottomEnd)
                .padding(GagaDimens.space8)
                .size(28.dp)
                .clip(CircleShape)
                .background(MediaLabelScrim),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.AutoMirrored.Filled.VolumeOff,
                contentDescription = "Cover video is muted. Tap to open with sound.",
                tint = Color.White,
                modifier = Modifier.size(16.dp),
            )
        }
    }
}

/** Extracts the first frame of a local or remote video for use as a poster. */
private fun extractVideoFrame(context: Context, url: String): Bitmap? = runCatching {
    val retriever = MediaMetadataRetriever()
    try {
        if (url.startsWith("http")) {
            retriever.setDataSource(url, HashMap())
        } else {
            retriever.setDataSource(context, Uri.parse(url))
        }
        retriever.getFrameAtTime(0, MediaMetadataRetriever.OPTION_CLOSEST_SYNC)
    } finally {
        retriever.release()
    }
}.getOrNull()

/** Full-screen cover-video player (platform VideoView with media controls). */
@Composable
private fun CoverVideoDialog(url: String, onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
            contentAlignment = Alignment.Center,
        ) {
            AndroidView(
                modifier = Modifier.fillMaxSize(),
                factory = { context ->
                    VideoView(context).apply {
                        setMediaController(MediaController(context).also { it.setAnchorView(this) })
                        if (url.startsWith("content://") || url.startsWith("http")) {
                            setVideoURI(Uri.parse(url))
                        } else {
                            setVideoPath(url)
                        }
                        setOnPreparedListener { it.isLooping = true }
                        setOnErrorListener { _, _, _ -> true }
                        start()
                    }
                },
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(GagaDimens.space12),
            ) {
                Icon(Icons.Filled.Close, contentDescription = "Close", tint = Color.White)
            }
        }
    }
}

/**
 * Owns the platform [MediaPlayer] + [TextureView] used by the inline cover
 * video. The player loops forever, is muted, and scales its output to
 * CENTER_CROP so the banner is always filled regardless of the clip's aspect
 * ratio. Every call is safe to make from the main thread.
 */
private class CoverVideoHolder {
    private var player: MediaPlayer? = null
    private var surface: Surface? = null
    private var prepared = false
    private var shouldPlay = false
    private var videoWidth = 0
    private var videoHeight = 0

    fun attach(context: Context, view: TextureView, url: String) {
        view.surfaceTextureListener = object : TextureView.SurfaceTextureListener {
            override fun onSurfaceTextureAvailable(st: SurfaceTexture, width: Int, height: Int) {
                val s = Surface(st)
                surface = s
                val mp = MediaPlayer()
                mp.setSurface(s)
                mp.setVolume(0f, 0f)
                mp.isLooping = true
                mp.setOnVideoSizeChangedListener { _, w, h ->
                    videoWidth = w
                    videoHeight = h
                    applyCenterCrop(view, w, h)
                }
                mp.setOnPreparedListener {
                    prepared = true
                    applyCenterCrop(view, videoWidth, videoHeight)
                    if (shouldPlay) runCatching { it.start() }
                }
                mp.setOnErrorListener { _, _, _ -> true }
                player = mp
                runCatching {
                    if (url.startsWith("http") || url.startsWith("content://")) {
                        mp.setDataSource(context, Uri.parse(url))
                    } else {
                        mp.setDataSource(url)
                    }
                    mp.prepareAsync()
                }.onFailure { release() }
            }

            override fun onSurfaceTextureSizeChanged(st: SurfaceTexture, width: Int, height: Int) {
                if (videoWidth > 0 && videoHeight > 0) applyCenterCrop(view, videoWidth, videoHeight)
            }

            override fun onSurfaceTextureDestroyed(st: SurfaceTexture): Boolean {
                release()
                return true
            }

            override fun onSurfaceTextureUpdated(st: SurfaceTexture) = Unit
        }
    }

    fun resume() {
        shouldPlay = true
        player?.takeIf { prepared }?.let { if (!it.isPlaying) runCatching { it.start() } }
    }

    fun pause() {
        shouldPlay = false
        player?.takeIf { prepared }?.let { if (it.isPlaying) runCatching { it.pause() } }
    }

    fun release() {
        prepared = false
        player?.let { mp ->
            runCatching { if (mp.isPlaying) mp.stop() }
            runCatching { mp.reset() }
            runCatching { mp.release() }
        }
        player = null
        surface?.release()
        surface = null
    }

    /** Scales the video to fill the view (CENTER_CROP) via a TextureView matrix. */
    private fun applyCenterCrop(view: TextureView, vw: Int, vh: Int) {
        val viewW = view.width.toFloat()
        val viewH = view.height.toFloat()
        if (viewW <= 0f || viewH <= 0f || vw <= 0 || vh <= 0) return
        val (scaleX, scaleY) = coverCropScale(viewW, viewH, vw.toFloat(), vh.toFloat())
        // TextureView already stretches the video to its view bounds. Correct
        // that base transform, rather than applying a raw video-pixel scale.
        view.setTransform(Matrix().apply {
            setScale(scaleX, scaleY, viewW / 2f, viewH / 2f)
        })
    }
}

/**
 * Full-screen, zoomable photo viewer for the cover photo and the avatar.
 * Pinch to zoom, drag to pan, double-tap to toggle zoom, and tap the close
 * button to dismiss. Shows a spinner while loading and a friendly message on
 * error so a broken URL never leaves a blank black screen.
 */
@Composable
private fun FullScreenPhotoDialog(url: String, onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        var scale by remember { mutableFloatStateOf(1f) }
        var offsetX by remember { mutableFloatStateOf(0f) }
        var offsetY by remember { mutableFloatStateOf(0f) }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black)
                .pointerInput(url) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(1f, 5f)
                        if (scale > 1f) {
                            offsetX += pan.x
                            offsetY += pan.y
                        } else {
                            offsetX = 0f
                            offsetY = 0f
                        }
                    }
                }
                .pointerInput(url) {
                    detectTapGestures(
                        onDoubleTap = {
                            if (scale > 1f) {
                                scale = 1f
                                offsetX = 0f
                                offsetY = 0f
                            } else {
                                scale = 2.5f
                            }
                        },
                    )
                },
            contentAlignment = Alignment.Center,
        ) {
            SubcomposeAsyncImage(
                model = url,
                contentDescription = "Photo",
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .graphicsLayer(
                        scaleX = scale,
                        scaleY = scale,
                        translationX = offsetX,
                        translationY = offsetY,
                    ),
                loading = {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = Color.White)
                    }
                },
                error = {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        Text(
                            text = "Couldn't load photo",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Color.White,
                        )
                    }
                },
            )
            IconButton(
                onClick = onDismiss,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(GagaDimens.space12),
            ) {
                Icon(Icons.Filled.Close, contentDescription = "Close", tint = Color.White)
            }
        }
    }
}

@Composable
private fun ProBadge() {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(ProfileGold)
            .padding(horizontal = GagaDimens.space6, vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Outlined.WorkspacePremium,
            contentDescription = null,
            tint = GagaOnGold,
            modifier = Modifier.size(14.dp),
        )
        Spacer(Modifier.width(2.dp))
        Text(
            text = "PRO",
            style = MaterialTheme.typography.labelSmall,
            color = GagaOnGold,
            fontWeight = FontWeight.Bold,
        )
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun CompletenessCard(percent: Int, privacy: app.gagachat.core.model.AccountPrivacy, onPrivacy: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = GagaDimens.space16)
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(GagaDimens.space16),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "Profile completeness",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Text(
                text = "$percent%",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        Spacer(Modifier.height(GagaDimens.space4))
        Text(
            text = "Add a bio, photo, and links to make your profile feel complete.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(GagaDimens.space12))
        LinearProgressIndicator(
            progress = { percent.coerceIn(0, 100) / 100f },
            modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(RoundedCornerShape(50)),
            color = MaterialTheme.colorScheme.primary,
            trackColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f),
        )
        Spacer(Modifier.height(GagaDimens.space12))
        FlowRow(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(GagaDimens.space8),
            verticalArrangement = Arrangement.spacedBy(GagaDimens.space4),
        ) {
            StatusTag("Online visibility: " + (if (privacy.onlineStatus == app.gagachat.core.model.PrivacyAudience.SAME_AS_LAST_SEEN) privacy.lastSeen.label else privacy.onlineStatus.label), onPrivacy)
            StatusTag("Friend list: " + privacy.friendList.label, onPrivacy)
        }
    }
}

@Composable
private fun StatusTag(label: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(MaterialTheme.colorScheme.primaryContainer)
            .heightIn(min = 48.dp)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = GagaDimens.space8, vertical = GagaDimens.space4),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            Icons.Filled.CheckCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(14.dp),
        )
        Spacer(Modifier.width(GagaDimens.space4))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.weight(1f, fill = false),
        )
    }
}


/**
 * Featured Wallet entry in the signed-in user's profile hub.
 * Navigation only: balances and transaction data remain owned by WalletScreen.
 */
@Composable
internal fun ProfileWalletCard(
    title: String,
    subtitle: String,
    actionLabel: String,
    contentDescription: String,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = GagaDimens.space16, vertical = GagaDimens.space8)
            .clip(RoundedCornerShape(22.dp))
            .background(Brush.linearGradient(listOf(GagaBrand, GagaBrandDeep)))
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = GagaDimens.space16, vertical = GagaDimens.space16),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(GagaDimens.space12),
    ) {
        Box(
            modifier = Modifier
                .size(48.dp)
                .clip(RoundedCornerShape(16.dp))
                .background(Color.White.copy(alpha = 0.16f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                Icons.Outlined.AccountBalanceWallet,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(25.dp),
            )
        }
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                color = Color.White,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.92f),
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = actionLabel,
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                fontWeight = FontWeight.Bold,
            )
        }
        Icon(
            Icons.AutoMirrored.Filled.KeyboardArrowRight,
            contentDescription = contentDescription,
            tint = Color.White,
            modifier = Modifier.size(26.dp),
        )
    }
}

/** Trailing chevron used by the Personal Hub rows. */
@Composable
private fun ChevronRight() {
    Icon(
        Icons.AutoMirrored.Filled.KeyboardArrowRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(GagaDimens.iconMedium),
    )
}

internal fun coverCropScale(viewWidth: Float, viewHeight: Float, videoWidth: Float, videoHeight: Float): Pair<Float, Float> {
    require(viewWidth > 0 && viewHeight > 0 && videoWidth > 0 && videoHeight > 0)
    val fit = maxOf(viewWidth / videoWidth, viewHeight / videoHeight)
    return (videoWidth * fit / viewWidth) to (videoHeight * fit / viewHeight)
}
