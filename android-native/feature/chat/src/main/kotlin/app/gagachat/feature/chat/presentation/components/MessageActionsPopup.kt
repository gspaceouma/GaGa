package app.gagachat.feature.chat.presentation.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import androidx.compose.ui.window.Popup
import androidx.compose.ui.window.PopupPositionProvider
import androidx.compose.ui.window.PopupProperties
import app.gagachat.core.ui.theme.ContextMenuSurface
import app.gagachat.core.ui.theme.ContextMenuContent
import app.gagachat.core.ui.theme.ContextMenuSecondary
import app.gagachat.core.ui.theme.ContextMenuDanger

internal data class MessageMenuAction(val label: String, val icon: ImageVector, val onClick: () -> Unit)

@Composable
internal fun MessageActionsPopup(anchor: Rect?, onDismiss: () -> Unit, content: @Composable ColumnScope.() -> Unit) {
    val density = LocalDensity.current
    val configuration = LocalConfiguration.current
    val margin = with(density) { 12.dp.roundToPx() }
    var above by remember { mutableStateOf(true) }
    var pointerX by remember { mutableStateOf<Float?>(null) }
    val provider = remember(anchor, margin) {
        object : PopupPositionProvider {
            override fun calculatePosition(anchorBounds: IntRect, windowSize: IntSize, layoutDirection: LayoutDirection, popupContentSize: IntSize): IntOffset {
                val bounds = anchor?.let { IntRect(it.left.toInt(), it.top.toInt(), it.right.toInt(), it.bottom.toInt()) }
                val placement = messageMenuPlacement(bounds, windowSize, popupContentSize, margin)
                above = placement.above
                pointerX = bounds?.center?.x?.minus(placement.offset.x)?.toFloat()
                return placement.offset
            }
        }
    }
    Popup(popupPositionProvider = provider, onDismissRequest = onDismiss,
        properties = PopupProperties(focusable = true, dismissOnBackPress = true, dismissOnClickOutside = true)) {
        val colors = darkColorScheme(
            surface = ContextMenuSurface, onSurface = ContextMenuContent,
            onSurfaceVariant = ContextMenuSecondary, primary = ContextMenuContent,
            error = ContextMenuDanger, outlineVariant = ContextMenuSecondary.copy(alpha = .25f),
        )
        MaterialTheme(colorScheme = colors) {
            Column(Modifier.testTag("message-action-popup").width(minOf(420.dp, (configuration.screenWidthDp.dp - 24.dp).coerceAtLeast(1.dp)))) {
                if (anchor != null && !above) MenuPointer(up = true, anchorX = pointerX)
                Surface(color = ContextMenuSurface, contentColor = ContextMenuContent,
                    shape = RoundedCornerShape(14.dp), shadowElevation = 12.dp) {
                    Column(Modifier.heightIn(max = configuration.screenHeightDp.dp * .7f)
                        .verticalScroll(rememberScrollState()).padding(vertical = 8.dp), content = content)
                }
                if (anchor != null && above) MenuPointer(up = false, anchorX = pointerX)
            }
        }
    }
}

@Composable
private fun ColumnScope.MenuPointer(up: Boolean, anchorX: Float?) {
    Canvas(Modifier.fillMaxWidth().height(8.dp)) {
        val edge = minOf(16.dp.toPx(), size.width / 2)
        val center = (anchorX ?: (size.width / 2)).coerceIn(edge, size.width - edge)
        val half = 9.dp.toPx()
        drawPath(Path().apply {
            if (up) { moveTo(center - half, size.height); lineTo(center, 0f); lineTo(center + half, size.height) }
            else { moveTo(center - half, 0f); lineTo(center + half, 0f); lineTo(center, size.height) }
            close()
        }, ContextMenuSurface)
    }
}

@Composable
internal fun MessageActionGrid(actions: List<MessageMenuAction>) {
    val configuration = LocalConfiguration.current
    val fontScale = LocalDensity.current.fontScale
    val columns = if (fontScale > 1.4f) 3 else if (configuration.screenWidthDp >= 340) 5 else 4
    Column(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) {
        actions.chunked(columns).forEach { row ->
            Row(Modifier.fillMaxWidth()) {
                row.forEach { action ->
                    Column(Modifier.weight(1f).clickable(role = Role.Button, onClickLabel = action.label, onClick = action.onClick)
                        .heightIn(min = 76.dp).padding(horizontal = 3.dp, vertical = 10.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(action.icon, contentDescription = null, modifier = Modifier.size(24.dp))
                        Text(action.label, style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
                    }
                }
                repeat(columns - row.size) { Spacer(Modifier.weight(1f)) }
            }
        }
    }
}
