package app.gagachat.core.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.dp

/**
 * Corner-radius scale. Each step is distinct (the previous scale had
 * `small == medium == 20.dp`, which collapsed two tiers into one) so nesting a
 * small shape inside a medium one reads as intentional rather than accidental.
 */
val GagaShapes = Shapes(
    extraSmall = RoundedCornerShape(6.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

/** Chat bubble corner radii \u2014 asymmetric so the "tail" side is tighter. */
val OutgoingBubbleShape = RoundedCornerShape(
    topStart = 18.dp,
    topEnd = 18.dp,
    bottomStart = 18.dp,
    bottomEnd = 6.dp,
)

val IncomingBubbleShape = RoundedCornerShape(
    topStart = 18.dp,
    topEnd = 18.dp,
    bottomStart = 6.dp,
    bottomEnd = 18.dp,
)
