package app.gagachat.core.ui.component

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.scale
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/** A single subtle entrance animation; it never adds a second mark or decorative ring. */
@Composable
fun GagaAnimatedLogo(
    modifier: Modifier = Modifier,
    size: Dp = 120.dp,
    elevation: Dp = 8.dp,
) {
    var entered by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { entered = true }
    val progress by animateFloatAsState(
        targetValue = if (entered) 1f else 0f,
        animationSpec = tween(520, easing = FastOutSlowInEasing),
        label = "GaGa logo entrance",
    )
    GagaLogo(
        modifier = modifier.scale(0.94f + 0.06f * progress).alpha(progress),
        size = size,
        elevation = elevation,
    )
}
