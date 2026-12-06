package app.gagachat.feature.chat.presentation.components

import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntRect
import androidx.compose.ui.unit.IntSize

internal data class MessageMenuPlacement(val offset: IntOffset, val above: Boolean)

/** Uses window coordinates and clamps the whole menu to the visible window. */
internal fun messageMenuPlacement(anchor: IntRect?, window: IntSize, menu: IntSize, margin: Int): MessageMenuPlacement {
    val maxX = (window.width - menu.width - margin).coerceAtLeast(0)
    val maxY = (window.height - menu.height - margin).coerceAtLeast(0)
    val minX = margin.coerceAtMost(maxX)
    val minY = margin.coerceAtMost(maxY)
    val x = ((anchor?.center?.x ?: (window.width / 2)) - menu.width / 2).coerceIn(minX, maxX)
    val aboveY = (anchor?.top ?: 0) - menu.height - margin
    val belowY = (anchor?.bottom ?: 0) + margin
    val above = anchor != null && aboveY >= minY
    val y = when {
        above -> aboveY
        anchor != null && belowY <= maxY -> belowY
        else -> (window.height - menu.height) / 2
    }.coerceIn(minY, maxY)
    return MessageMenuPlacement(IntOffset(x, y), above)
}
