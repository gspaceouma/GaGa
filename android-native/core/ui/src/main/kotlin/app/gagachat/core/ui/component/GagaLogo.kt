package app.gagachat.core.ui.component

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.gagachat.core.ui.R
import app.gagachat.core.ui.theme.GagaDimens

/** The official GaGa master artwork. The wordmark is part of the image itself. */
@Composable
fun GagaLogo(
    modifier: Modifier = Modifier,
    size: Dp = 120.dp,
    elevation: Dp = 8.dp,
) {
    Box(
        modifier = modifier
            .size(size)
            .shadow(elevation, RoundedCornerShape(size * 0.22f))
            .clip(RoundedCornerShape(size * 0.22f)),
    ) {
        Image(
            painter = painterResource(R.drawable.ic_gaga_logo),
            contentDescription = "GaGa",
            contentScale = ContentScale.Fit,
            modifier = Modifier.size(size),
        )
    }
}

/** Compact G-shaped speech-bubble submark derived from the official master logo. */
@Composable
fun GagaMark(
    modifier: Modifier = Modifier,
    size: Dp = 32.dp,
) {
    Image(
        painter = painterResource(R.drawable.ic_gaga_mark),
        contentDescription = "GaGa",
        contentScale = ContentScale.Fit,
        modifier = modifier.size(size),
    )
}

/** Official logo with optional product tagline; never duplicates the GaGa wordmark. */
@Composable
fun GagaBrandHeader(
    modifier: Modifier = Modifier,
    logoSize: Dp = 112.dp,
    tagline: String? = null,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        GagaAnimatedLogo(size = maxOf(logoSize, 96.dp))
        if (tagline != null) {
            Spacer(Modifier.height(GagaDimens.space12))
            Text(
                text = tagline,
                style = androidx.compose.material3.MaterialTheme.typography.bodyMedium,
                color = androidx.compose.material3.MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
