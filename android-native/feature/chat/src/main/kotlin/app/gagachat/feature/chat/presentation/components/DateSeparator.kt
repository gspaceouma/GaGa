package app.gagachat.feature.chat.presentation.components

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import app.gagachat.core.ui.component.MessengerDateChip
import app.gagachat.core.ui.theme.GagaDimens
import app.gagachat.core.ui.util.TimeFormat

/**
 * Day boundary marker.
 *
 * The reference design floats the date in a translucent chip instead of a bare
 * line of grey text, so the marker reads as a *label on the canvas* rather than
 * as content. [MessengerDateChip] owns the uppercase formatting and the pill
 * shape; this wrapper only positions it.
 */
@Composable
fun DateSeparator(epochMillis: Long, modifier: Modifier = Modifier) {
    Box(
        modifier = modifier
            .fillMaxWidth()
            .padding(vertical = GagaDimens.space4),
        contentAlignment = Alignment.Center,
    ) {
        MessengerDateChip(text = TimeFormat.daySeparator(epochMillis))
    }
}
