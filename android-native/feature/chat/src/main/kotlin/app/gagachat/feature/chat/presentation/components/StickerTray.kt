package app.gagachat.feature.chat.presentation.components

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.gagachat.core.data.media.Sticker
import app.gagachat.core.data.media.StickerPack
import coil.compose.AsyncImage

/**
 * Sticker tray: a "Recent" strip followed by one section per bundled pack.
 *
 * Stickers are plain PNGs in the APK assets, so the tray renders instantly and
 * offline. Tapping a sticker sends it immediately and closes the tray - an extra
 * "send" confirmation step is friction nobody wants for a one-tap reaction.
 */
@Composable
fun StickerTray(
    packs: List<StickerPack>,
    recentAssetPaths: List<String>,
    onPick: (Sticker) -> Unit,
    modifier: Modifier = Modifier,
) {
    val byPath = remember(packs) {
        packs.flatMap { it.stickers }.associateBy { it.assetPath }
    }
    val recents = remember(recentAssetPaths, byPath) {
        recentAssetPaths.mapNotNull { byPath[it] }
    }

    Column(modifier = modifier.fillMaxWidth()) {
        if (recents.isNotEmpty()) {
            SectionHeader("Recent")
            StickerGrid(stickers = recents, onPick = onPick)
        }
        packs.forEach { pack ->
            SectionHeader(pack.name)
            StickerGrid(stickers = pack.stickers, onPick = onPick)
        }
        if (packs.isEmpty()) {
            Box(
                modifier = Modifier.fillMaxWidth().padding(24.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = "No sticker packs installed.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String) {
    Text(
        text = title,
        style = MaterialTheme.typography.titleSmall,
        fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
    )
}

@Composable
private fun StickerGrid(
    stickers: List<Sticker>,
    onPick: (Sticker) -> Unit,
) {
    LazyVerticalGrid(
        columns = GridCells.Fixed(4),
        modifier = Modifier
            .fillMaxWidth()
            // The tray lives inside a bottom sheet; cap the grid so the sheet
            // never grows past the screen on a short device.
            .heightIn(max = 320.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        userScrollEnabled = true,
    ) {
        items(stickers, key = { it.assetPath }) { sticker ->
            Box(
                modifier = Modifier
                    .aspectRatio(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                    .clickable { onPick(sticker) }
                    .padding(6.dp),
                contentAlignment = Alignment.Center,
            ) {
                AsyncImage(
                    model = "file:///android_asset/${sticker.assetPath}",
                    contentDescription = "Sticker ${sticker.id}",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.fillMaxWidth().aspectRatio(1f),
                )
            }
        }
    }
}
