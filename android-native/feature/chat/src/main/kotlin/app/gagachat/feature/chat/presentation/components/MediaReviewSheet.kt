package app.gagachat.feature.chat.presentation.components

import android.net.Uri
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.platform.testTag
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.material3.FilterChip
import androidx.compose.material3.AlertDialog
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.Dispatchers
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.outlined.Restore
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Switch
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.gagachat.core.ui.component.MessengerPillButton
import app.gagachat.core.ui.theme.GagaDimens
import app.gagachat.core.ui.theme.formatAttachmentSize
import coil.compose.AsyncImage

/** Upload ceiling for chat video, stated in the review UI. */
private const val VIDEO_LIMIT_BYTES = 100L * 1000L * 1000L

/**
 * F10: review step shown after the user picks photos. Lets them reorder the
 * selection, drop any they don't want, and attach a caption before sending.
 * The ordered result is handed back so it can be sent as one album (F13).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MediaReviewSheet(
    uris: List<Uri>,
    onDismiss: () -> Unit,
    onSend: (List<Uri>, String, Boolean) -> Unit,
    recipientName: String? = null,
    onSendViewOnce: ((Uri) -> Unit)? = null,
) {
    var ordered by remember(uris) { mutableStateOf(uris.distinct().take(10)) }
    // Keep original picks local to this review session. Editing never mutates
    // the source photo and the user can revert without re-opening the picker.
    var originalByEdited by remember(uris) { mutableStateOf<Map<Uri, Uri>>(emptyMap()) }
    var caption by remember { mutableStateOf("") }
    var editingUri by remember { mutableStateOf<Uri?>(null) }
    var previewUri by remember { mutableStateOf<Uri?>(null) }
    var sendOriginal by remember { mutableStateOf(false) }
    var viewOnce by remember { mutableStateOf(false) }
    androidx.compose.runtime.LaunchedEffect(ordered.size) { if (ordered.size != 1) viewOnce = false }
    val sendSelection = {
        if (viewOnce && ordered.size == 1 && onSendViewOnce != null) onSendViewOnce(ordered.first())
        else onSend(ordered, caption, sendOriginal)
    }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var pendingSave by remember { mutableStateOf<Uri?>(null) }
    var saveStatus by remember { mutableStateOf<String?>(null) }
    val saveCopy = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { destination ->
        val source = pendingSave
        pendingSave = null
        if (destination != null && source != null) scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val input = context.contentResolver.openInputStream(source) ?: error("Source unavailable")
                    input.use { stream ->
                        val output = context.contentResolver.openOutputStream(destination) ?: error("Destination unavailable")
                        output.use { stream.copyTo(it) }
                    }
                }
                saveStatus = "Photo copy saved"
            } catch (cancelled: kotlinx.coroutines.CancellationException) { throw cancelled }
            catch (error: Exception) { saveStatus = "Couldn't save the photo. Choose another location and try again." }
        }
    }
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    ModalBottomSheet(onDismissRequest = onDismiss, sheetState = sheetState) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .heightIn(min = 360.dp, max = 720.dp)
                .imePadding()
                .padding(horizontal = GagaDimens.space20),
        ) {
            Column(
                modifier = Modifier
                    .weight(1f, fill = false)
                    .verticalScroll(rememberScrollState()),
            ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "All photos",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                // "1 of N" selection badge, matching the reference's counter.
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.surfaceVariant,
                ) {
                    Text(
                        text = "${ordered.size} of 10",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                    )
                }
            }
            recipientName?.let { name ->
                androidx.compose.material3.Surface(color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(12.dp), modifier = Modifier.fillMaxWidth().padding(top = 8.dp)) {
                    Text("To: $name", style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSecondaryContainer, modifier = Modifier.padding(12.dp))
                }
            }
            Spacer(Modifier.size(GagaDimens.space4))
            Text(
                text = "${ordered.size}/10 selected · edit, reorder, restore originals or remove before sending",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.size(GagaDimens.space12))
            // Three fixed columns: the reference grid reads as a contact sheet,
            // and a fixed count keeps tile size stable across screen widths.
            LazyVerticalGrid(
                columns = GridCells.Fixed(3),
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 340.dp),
                horizontalArrangement = Arrangement.spacedBy(GagaDimens.space8),
                verticalArrangement = Arrangement.spacedBy(GagaDimens.space8),
            ) {
                itemsIndexed(ordered, key = { _, uri -> uri.toString() }) { index, uri ->
                    ReviewTile(
                        uri = uri,
                        position = index + 1,
                        canMoveEarlier = index > 0,
                        canMoveLater = index < ordered.lastIndex,
                        onMoveEarlier = {
                            ordered = ordered.toMutableList().apply { add(index - 1, removeAt(index)) }
                        },
                        onMoveLater = {
                            ordered = ordered.toMutableList().apply { add(index + 1, removeAt(index)) }
                        },
                        onRemove = {
                            ordered = ordered.toMutableList().apply { removeAt(index) }
                        },
                        onEdit = { editingUri = uri },
                        onPreview = { previewUri = uri },
                        canRestoreOriginal = originalByEdited.containsKey(uri),
                        onRestoreOriginal = {
                            val original = originalByEdited[uri] ?: uri
                            ordered = ordered.map { if (it == uri) original else it }
                            originalByEdited = originalByEdited - uri
                        },
                    )
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Original photo quality", style = MaterialTheme.typography.bodyLarge)
                    Text("Keep full resolution when available. Large originals may be rejected by upload limits.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Switch(checked = sendOriginal, onCheckedChange = { sendOriginal = it })
            }
            Spacer(Modifier.size(GagaDimens.space12))
            OutlinedTextField(
                value = caption,
                onValueChange = { caption = it },
                label = { Text("Caption") },
                placeholder = { Text("Add a message with your photos") },
                modifier = Modifier.fillMaxWidth(),
                maxLines = 3,
                enabled = !viewOnce,
            )
            if (onSendViewOnce != null) FilterChip(selected = viewOnce, enabled = ordered.size == 1,
                onClick = { viewOnce = !viewOnce }, label = { Text("View once · one photo, no caption") })
            if (viewOnce) Text("JPEG, PNG or WebP up to 10 MB. The recipient can open it once within 7 days. Opening consumes it even if the download is interrupted.", style = MaterialTheme.typography.bodySmall)
            Text(
                "Original photo quality is retained unless you edit an image. Edited copies are non-destructive.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.size(GagaDimens.space4))
            // Stated up front so a large video fails at pick time with a clear
            // reason instead of silently failing at upload.
            Text(
                text = "Videos must be ${formatAttachmentSize(VIDEO_LIMIT_BYTES)} or less to send.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.size(GagaDimens.space12))
            }
            Surface(
                modifier = Modifier.fillMaxWidth(),
                color = MaterialTheme.colorScheme.surface,
                tonalElevation = 3.dp,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(vertical = 10.dp),
                    horizontalArrangement = Arrangement.spacedBy(GagaDimens.space8),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    MessengerPillButton(
                        text = "Edit",
                        onClick = { ordered.firstOrNull()?.let { editingUri = it } },
                        filled = false,
                        enabled = ordered.isNotEmpty(),
                        icon = Icons.Outlined.Edit,
                    )
                    Spacer(Modifier.weight(1f))
                    MessengerPillButton(
                        text = "Send (${ordered.size})",
                        onClick = { sendSelection() },
                        enabled = ordered.isNotEmpty(),
                        icon = Icons.AutoMirrored.Filled.Send,
                        modifier = Modifier.testTag("media-review-send"),
                    )
                }
            }
        }
    }
    previewUri?.let { selected ->
        Dialog(
            onDismissRequest = { previewUri = null },
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            app.gagachat.core.ui.theme.GagaMediaTheme {
                Surface(Modifier.fillMaxSize(), color = androidx.compose.ui.graphics.Color.Black) {
                    Column(Modifier.fillMaxSize().systemBarsPadding().imePadding().padding(16.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(onClick = { previewUri = null }) { Text("Back") }
                            Spacer(Modifier.weight(1f))
                            TextButton(onClick = {
                                pendingSave = selected
                                val mime = runCatching { context.contentResolver.getType(selected) }.getOrNull()
                                val extension = when (mime) { "image/png" -> "png"; "image/webp" -> "webp"; "image/heic" -> "heic"; else -> selected.path?.substringAfterLast('.', "")?.takeIf { it in listOf("jpg", "jpeg", "png", "webp", "heic") } ?: "jpg" }
                                saveCopy.launch("GaGa-photo.$extension")
                            }) { Text("Save copy") }
                            TextButton(onClick = {
                                previewUri = null
                                editingUri = selected
                            }) { Text("Edit") }
                        }
                        AsyncImage(
                            model = selected,
                            contentDescription = "Full-screen photo preview",
                            modifier = Modifier.fillMaxWidth().weight(1f),
                            contentScale = ContentScale.Fit,
                        )
                        OutlinedTextField(value = caption, onValueChange = { caption = it },
                            enabled = !viewOnce,
                            placeholder = { Text("Add a caption…") }, modifier = Modifier.fillMaxWidth().testTag("photo-fullscreen-caption"), maxLines = 2,
                            colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
                                focusedTextColor = androidx.compose.ui.graphics.Color.White,
                                unfocusedTextColor = androidx.compose.ui.graphics.Color.White,
                                focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                                focusedPlaceholderColor = androidx.compose.ui.graphics.Color.LightGray,
                                unfocusedPlaceholderColor = androidx.compose.ui.graphics.Color.LightGray))
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            FilterChip(selected = sendOriginal, onClick = { sendOriginal = !sendOriginal }, label = { Text("Original / HD") },
                                colors = androidx.compose.material3.FilterChipDefaults.filterChipColors(labelColor = androidx.compose.ui.graphics.Color.White))
                            Spacer(Modifier.weight(1f))
                            Button(modifier = Modifier.testTag("photo-fullscreen-send"), onClick = { previewUri = null; sendSelection() }) { Text("Send (${ordered.size})") }
                        }
                        if (onSendViewOnce != null) FilterChip(selected = viewOnce, enabled = ordered.size == 1,
                            onClick = { viewOnce = !viewOnce }, label = { Text("View once · one photo, no caption") })
                        Text(recipientName?.let { "To: $it" } ?: "Review before sending",
                            modifier = Modifier.fillMaxWidth().padding(8.dp),
                            color = androidx.compose.ui.graphics.Color.White,
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
    saveStatus?.let { status -> AlertDialog(onDismissRequest = { saveStatus = null },
        text = { Text(status) }, confirmButton = { TextButton(onClick = { saveStatus = null }) { Text("OK") } }) }
    editingUri?.let { selected ->
        PhotoEditorDialog(
            uri = selected,
            onSave = { edited ->
                val original = originalByEdited[selected] ?: selected
                originalByEdited = (originalByEdited - selected) + (edited to original)
                ordered = ordered.map { if (it == selected) edited else it }
                editingUri = null
            },
            onDismiss = { editingUri = null },
        )
    }
}

@Composable
private fun ReviewTile(
    uri: Uri,
    position: Int,
    canMoveEarlier: Boolean,
    canMoveLater: Boolean,
    onMoveEarlier: () -> Unit,
    onMoveLater: () -> Unit,
    onRemove: () -> Unit,
    onEdit: () -> Unit,
    onPreview: () -> Unit,
    canRestoreOriginal: Boolean,
    onRestoreOriginal: () -> Unit,
) {
    Box(
        modifier = Modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        AsyncImage(
            model = uri,
            contentDescription = "Selected photo $position",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().aspectRatio(1f)
                .clickable(onClick = onPreview),
        )
        Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.6f),
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(4.dp)
                .size(22.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Text(
                    text = position.toString(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onPrimary,
                )
            }
        }
        IconButton(
            onClick = onRemove,
            modifier = Modifier.align(Alignment.TopEnd).size(28.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.6f),
                modifier = Modifier.size(22.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Filled.Close,
                        contentDescription = "Remove photo $position",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
        }
        IconButton(
            onClick = onEdit,
            modifier = Modifier.align(Alignment.Center).size(40.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.65f),
            ) {
                Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                    Icon(Icons.Outlined.Edit, contentDescription = "Edit photo $position",
                        tint = MaterialTheme.colorScheme.onPrimary,
                        modifier = Modifier.size(20.dp))
                }
            }
        }
        if (canRestoreOriginal) {
            IconButton(
                onClick = onRestoreOriginal,
                modifier = Modifier.align(Alignment.CenterEnd).size(40.dp),
            ) {
                Surface(shape = CircleShape,
                    color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.65f)) {
                    Box(Modifier.size(36.dp), contentAlignment = Alignment.Center) {
                        Icon(Icons.Outlined.Restore,
                            contentDescription = "Restore original photo $position",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth(),
            horizontalArrangement = Arrangement.Center,
        ) {
            IconButton(onClick = onMoveEarlier, enabled = canMoveEarlier, modifier = Modifier.size(30.dp)) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.6f),
                    modifier = Modifier.size(24.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowLeft,
                            contentDescription = "Move earlier",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            IconButton(onClick = onMoveLater, enabled = canMoveLater, modifier = Modifier.size(30.dp)) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.6f),
                    modifier = Modifier.size(24.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            Icons.AutoMirrored.Filled.KeyboardArrowRight,
                            contentDescription = "Move later",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
    }
}
