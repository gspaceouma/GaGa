package app.gagachat.feature.chat.presentation.components

import android.net.Uri
import android.content.Intent
import android.content.ClipData
import androidx.core.content.FileProvider
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.material3.*
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.ChevronLeft
import androidx.compose.material.icons.outlined.Crop
import androidx.compose.material.icons.outlined.TextFields
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material.icons.outlined.ChevronRight
import kotlinx.coroutines.launch
import app.gagachat.feature.chat.presentation.mediaActionMessage
import dagger.hilt.android.EntryPointAccessors
import android.widget.MediaController
import android.widget.VideoView
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.rememberUpdatedState
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.gagachat.core.model.Message
import app.gagachat.core.ui.component.MessengerToolRailButton
import app.gagachat.core.model.MessageType
import coil.compose.SubcomposeAsyncImage

/**
 * Full-screen media viewer for photo and video messages. Photos support
 * pinch-to-zoom and pan; videos play inline via a platform [VideoView] with the
 * standard media controller. Renders as a full-bleed dialog so it can be opened
 * from anywhere in the conversation without a navigation route.
 */
@Composable
fun MediaViewerOverlay(
    message: Message,
    onDismiss: () -> Unit,
    initiallyMuted: Boolean = false,
    onForward: ((Message) -> Unit)? = null,
    onFavorite: ((Message) -> Unit)? = null,
    onEditCopy: ((Uri) -> Unit)? = null,
    onLocate: (() -> Unit)? = null,
    onAllMedia: (() -> Unit)? = null,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val saver = rememberDocumentSaver()
    val opener = rememberDocumentOpener()
    val resolver = remember(context) { EntryPointAccessors.fromApplication(context.applicationContext, MediaResolverEntryPoint::class.java).mediaUrlResolver() }
    var page by remember(message.localId) { androidx.compose.runtime.mutableIntStateOf(0) }
    val urls = message.allMediaUrls
    val url = urls.getOrNull(page) ?: message.mediaUrl
    val active = app.gagachat.feature.chat.presentation.selectedMediaMessage(message, url)
    val fileMessage = mediaActionMessage(message, url)
    var actions by remember(message.localId) { mutableStateOf(false) }
    var videoMuted by remember(message.localId) { mutableStateOf(initiallyMuted) }
    var busy by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<String?>(null) }
    var editing by remember { mutableStateOf<Uri?>(null) }
    var extracting by remember { mutableStateOf<Uri?>(null) }
    var translatingDoc by remember { mutableStateOf<java.io.File?>(null) }
    fun withFile(action: (java.io.File) -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try { action(resolveDocumentFile(context, resolver, fileMessage)) }
            catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (error: Exception) { failure = "Couldn't open this media. Check your connection and try again." }
            finally { busy = false }
        }
    }
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            when (message.type) {
                MessageType.VIDEO -> VideoPane(message = active, isMuted = videoMuted)
                else -> androidx.compose.runtime.key(url) { ImagePane(message = active) }
            }

            // Vertical tool rail. Circular translucent buttons sit over the
            // media itself (rather than in a black bar) so the image keeps the
            // full screen and the controls stay reachable with one thumb.
            Column(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .systemBarsPadding()
                    .padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                MessengerToolRailButton(
                    icon = Icons.Filled.Close,
                    label = "Close",
                    onClick = onDismiss,
                )
                if (message.type == MessageType.VIDEO) {
                    MessengerToolRailButton(
                        icon = if (videoMuted) Icons.Filled.VolumeOff else Icons.AutoMirrored.Filled.VolumeUp,
                        label = if (videoMuted) "Turn on video sound" else "Play video silently",
                        onClick = { videoMuted = !videoMuted },
                    )
                }
                if (busy) {
                    CircularProgressIndicator(modifier = Modifier.size(32.dp), color = Color.White)
                }
                if (message.type == MessageType.IMAGE) {
                    MessengerToolRailButton(
                        icon = Icons.Outlined.TextFields,
                        label = "Extract text",
                        enabled = !busy,
                        onClick = { withFile { file -> extracting = Uri.fromFile(file) } },
                    )
                    if (onEditCopy != null) {
                        MessengerToolRailButton(
                            icon = Icons.Outlined.Crop,
                            label = "Edit photo",
                            enabled = !busy,
                            onClick = { withFile { file -> editing = Uri.fromFile(file) } },
                        )
                    }
                }
                if (message.type == MessageType.FILE) {
                    MessengerToolRailButton(
                        icon = Icons.Outlined.Translate,
                        label = "Translate document",
                        enabled = !busy,
                        onClick = {
                            withFile { file ->
                                if (isTranslatableDocument(file.name)) {
                                    translatingDoc = file
                                } else {
                                    failure = "Only PDF documents can be translated on this " +
                                        "device. Open other formats in another app."
                                }
                            }
                        },
                    )
                }
                MessengerToolRailButton(
                    icon = Icons.Filled.Download,
                    label = "Save to device",
                    enabled = !busy,
                    onClick = { saver.save(fileMessage) },
                )
                MessengerToolRailButton(
                    icon = Icons.Default.MoreVert,
                    label = "More media actions",
                    enabled = !busy,
                    onClick = { actions = true },
                )
            }
            if (urls.size > 1) Row(Modifier.align(Alignment.BottomCenter).systemBarsPadding().padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(enabled = page > 0, onClick = { page-- }) { Icon(Icons.Outlined.ChevronLeft, "Previous image", tint = Color.White) }
                Text("${page + 1}/${urls.size}", color = Color.White)
                IconButton(enabled = page < urls.lastIndex, onClick = { page++ }) { Icon(Icons.Outlined.ChevronRight, "Next image", tint = Color.White) }
            }
        }
    }
    if (actions) MediaActionsSheet(isImage = message.type == MessageType.IMAGE,
        isMuted = videoMuted,
        onToggleSound = if (message.type == MessageType.VIDEO) ({ videoMuted = !videoMuted; actions = false }) else null,
        onDismiss = { actions = false },
        onSave = { actions = false; saver.save(fileMessage) },
        onOpen = { actions = false; opener.open(fileMessage) },
        onShare = { actions = false; withFile { file ->
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = documentMime(fileMessage, file.name)
                putExtra(Intent.EXTRA_STREAM, uri)
                clipData = ClipData.newRawUri("GaGa media", uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Share media"))
        } },
        onExtract = { actions = false; withFile { file -> extracting = Uri.fromFile(file) } },
        onForward = onForward?.let { callback -> { actions = false; callback(active) } },
        onFavorite = onFavorite?.let { callback -> { actions = false; callback(active) } },
        onEdit = onEditCopy?.let { { actions = false; withFile { file -> editing = Uri.fromFile(file) } } },
        onLocate = onLocate?.let { callback -> { actions = false; callback() } },
        onAllMedia = onAllMedia?.let { callback -> { actions = false; callback() } })
    editing?.let { uri -> PhotoEditorDialog(uri, onSave = { edited -> editing = null; onEditCopy?.invoke(edited) }, onDismiss = { editing = null }) }
    extracting?.let { uri -> ImageTextDialog(uri, onDismiss = { extracting = null }) }
    translatingDoc?.let { file -> DocumentTranslationDialog(file, onDismiss = { translatingDoc = null }) }
    DocumentSaveOverlay(state = saver.state, onDismiss = saver::dismiss)
    DocumentOpenOverlay(state = opener.state, onDismiss = opener::dismiss)
    failure?.let { text -> AlertDialog(onDismissRequest = { failure = null }, text = { Text(text) }, confirmButton = { TextButton(onClick = { failure = null }) { Text("OK") } }) }
}

@Composable
private fun ImagePane(message: Message) {
    var refreshAttempt by remember(message.localId, message.mediaUrl) {
        androidx.compose.runtime.mutableIntStateOf(0)
    }
    val signed = rememberSignedMediaUrl(message.mediaUrl, refreshKey = refreshAttempt)
    val model = rememberExistingLocalMedia(message.localMediaPath) ?: signed
    var scale by remember { mutableFloatStateOf(1f) }
    var offsetX by remember { mutableFloatStateOf(0f) }
    var offsetY by remember { mutableFloatStateOf(0f) }

    if (model.isNullOrBlank()) {
        ViewerMessage("Photo unavailable", onRetry = { refreshAttempt++ })
        return
    }

    SubcomposeAsyncImage(
        model = model,
        contentDescription = "Photo. Pinch to zoom, double-tap to zoom or reset.",
        contentScale = ContentScale.Fit,
        modifier = Modifier
            .fillMaxSize()
            .pointerInput(Unit) {
                detectTransformGestures { _, pan, zoom, _ ->
                    val nextScale = (scale * zoom).coerceIn(1f, 5f)
                    scale = nextScale
                    // Keep the image within the viewport. Unbounded translation
                    // made it possible to fling the photo completely off-screen.
                    offsetX = if (nextScale <= 1f) 0f else
                        clampMediaViewerOffset(offsetX + pan.x, size.width.toFloat(), nextScale)
                    offsetY = if (nextScale <= 1f) 0f else
                        clampMediaViewerOffset(offsetY + pan.y, size.height.toFloat(), nextScale)
                }
            }
            .pointerInput(Unit) {
                detectTapGestures(onDoubleTap = {
                    if (scale > 1.05f) {
                        scale = 1f
                        offsetX = 0f
                        offsetY = 0f
                    } else {
                        scale = 2.5f
                        offsetX = 0f
                        offsetY = 0f
                    }
                })
            }
            .graphicsLayer(
                scaleX = scale,
                scaleY = scale,
                translationX = offsetX,
                translationY = offsetY,
            ),
        loading = { ViewerLoading() },
        error = { ViewerMessage("Couldn't load photo", onRetry = { refreshAttempt++ }) },
    )
}

/** Clamp photo panning so a zoomed image cannot be moved entirely off-screen. */
internal fun clampMediaViewerOffset(offsetPx: Float, viewportPx: Float, scale: Float): Float {
    val safeScale = scale.coerceIn(1f, 5f)
    val maxOffset = (viewportPx.coerceAtLeast(0f) * (safeScale - 1f) / 2f).coerceAtLeast(0f)
    return offsetPx.coerceIn(-maxOffset, maxOffset)
}

@Composable
private fun VideoPane(message: Message, isMuted: Boolean) {
    var refreshAttempt by remember(message.localId, message.mediaUrl) {
        androidx.compose.runtime.mutableIntStateOf(0)
    }
    val signed = rememberSignedMediaUrl(message.mediaUrl, refreshKey = refreshAttempt)
    val source = rememberExistingLocalMedia(message.localMediaPath) ?: signed
    if (source.isNullOrBlank()) {
        ViewerMessage("Video unavailable", onRetry = { refreshAttempt++ })
        return
    }
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val video = remember(context, source) { VideoView(context) }
    val currentMuted by rememberUpdatedState(isMuted)
    var player by remember(video) { mutableStateOf<android.media.MediaPlayer?>(null) }
    var failed by remember(video) { mutableStateOf(false) }
    LaunchedEffect(player, isMuted) {
        val volume = if (isMuted) 0f else 1f
        runCatching { player?.setVolume(volume, volume) }
    }
    DisposableEffect(video, lifecycle) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_STOP) video.pause()
        }
        lifecycle.addObserver(observer)
        onDispose {
            lifecycle.removeObserver(observer)
            video.setOnPreparedListener(null)
            video.setOnErrorListener(null)
            video.stopPlayback()
        }
    }
    if (failed) {
        ViewerMessage("Couldn't play video.", onRetry = { failed = false; refreshAttempt++ })
        return
    }
    androidx.compose.runtime.key(source) {
        AndroidView(
            modifier = Modifier.fillMaxSize(),
            factory = {
                video.apply {
                    setMediaController(MediaController(context).also { it.setAnchorView(this) })
                    setOnPreparedListener { prepared ->
                        player = prepared
                        val volume = if (currentMuted) 0f else 1f
                        prepared.setVolume(volume, volume)
                        prepared.isLooping = false
                        if (!lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) pause()
                    }
                    setOnErrorListener { _, _, _ -> failed = true; true }
                    if (source.startsWith("content://") || source.startsWith("http")) {
                        setVideoURI(Uri.parse(source))
                    } else {
                        setVideoPath(source)
                    }
                    start()
                }
            },
        )
    }
}

@Composable
private fun ViewerLoading() {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        CircularProgressIndicator(color = Color.White)
    }
}

@Composable
private fun ViewerMessage(text: String, onRetry: (() -> Unit)? = null) {
    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(24.dp),
        ) {
            Icon(
                Icons.Filled.ErrorOutline,
                contentDescription = null,
                tint = Color.White,
                modifier = Modifier.size(48.dp),
            )
            Text(
                text = text,
                color = Color.White,
                textAlign = TextAlign.Center,
                style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.padding(top = 12.dp),
            )
            if (onRetry != null) {
                TextButton(onClick = onRetry) {
                    Text("Try again", color = Color.White)
                }
            }
        }
    }
}
