package app.gagachat.core.ui.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.gagachat.core.model.UserStatus
import app.gagachat.core.ui.theme.GagaDimens
import app.gagachat.core.ui.theme.GagaTheme

/**
 * The standard GaGa top bar. On secondary screens it can show a two-line
 * title/subtitle; on the chat screen it additionally renders the peer's avatar
 * and makes the whole header tappable so the user can jump straight to the
 * profile (Phase 1.2 of the Chat Room architecture).
 *
 * Design: a clean surface bar with a single hairline separator beneath it, so
 * the header reads as a distinct zone from the scrolling content without the
 * heavy shadow of a default elevation. The brand wordmark is tinted with the
 * primary (green) accent on primary screens.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GagaTopAppBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    brandMark: Boolean = false,
    compactHeader: Boolean = false,
    titleHighlight: String? = null,
    avatarUrl: String? = null,
    avatarStatus: UserStatus? = null,
    /** Explicit identity-avatar size; chat uses 38dp so the peer is recognisable. */
    avatarSize: Dp? = null,
    /** Floor for the bar height; chat pins 56dp so the toolbar never collapses. */
    minHeaderHeight: Dp? = null,
    onTitleClick: (() -> Unit)? = null,
    containerColor: Color = MaterialTheme.colorScheme.surface,
    showDivider: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val layoutSize = app.gagachat.core.ui.theme.LocalGagaLayoutSize.current
    val density = LocalDensity.current
    val effectiveTextScale = maxOf(
        density.fontScale,
        MaterialTheme.typography.titleMedium.fontSize.value / 16f,
    )
    // At 200% font scale a two-line identity consumes the entire top bar.
    // Keep the peer name and all 48dp actions visible; presence remains in
    // the chat info screen when the second line cannot fit safely.
    val subtitleText = subtitle?.takeIf { it.isNotBlank() && effectiveTextScale < 1.65f }
    val textHeight = with(density) {
        if (subtitleText == null) MaterialTheme.typography.titleLarge.lineHeight.toDp()
        else MaterialTheme.typography.titleMedium.lineHeight.toDp() + MaterialTheme.typography.bodySmall.lineHeight.toDp()
    }
    val highlightedTitle: AnnotatedString = if (!titleHighlight.isNullOrBlank() && title.endsWith(titleHighlight)) {
        buildAnnotatedString {
            append(title.removeSuffix(titleHighlight))
            withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary)) { append(titleHighlight) }
        }
    } else AnnotatedString(title)
    Column(modifier = modifier) {
        TopAppBar(
            // A stable baseline prevents oversized empty header bands, while
            // still allowing a taller touch-safe title at accessibility scales.
            // Derive height from the active typography. A fixed upper cap clips
            // titles at system accessibility scales above 200%.
            expandedHeight = (textHeight + if (compactHeader) 6.dp else 10.dp)
                .coerceAtLeast(minHeaderHeight ?: layoutSize.headerDp.dp),
            title = {
                val headerModifier = if (onTitleClick != null) {
                    Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onTitleClick)
                } else {
                    Modifier
                }
                BoxWithConstraints(modifier = Modifier.fillMaxWidth()) {
                val smallTitleSpace = maxWidth < 185.dp || effectiveTextScale > 1.35f
                val showBrandLogo = brandMark && !(maxWidth < 120.dp && effectiveTextScale > 1.35f)
                Row(
                    modifier = headerModifier.fillMaxWidth().heightIn(min = 48.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (showBrandLogo) {
                        // Brand anchor: the GaGa mark sits to the left of the
                        // wordmark on primary screens (home) so the logo is
                        // always visible.
                        GagaMark(size = if (smallTitleSpace) 28.dp else 36.dp)
                        Spacer(Modifier.width(8.dp))
                    } else if (avatarUrl != null || avatarStatus != null || onTitleClick != null) {
                        // Chat header identity: real avatar (or initials fallback)
                        // with a live presence dot, then the name + subtitle.
                        GagaAvatar(
                            imageUrl = avatarUrl,
                            name = title,
                            size = avatarSize
                                ?: if (compactHeader || smallTitleSpace) 30.dp else GagaDimens.avatarSmall,
                            status = avatarStatus,
                            showStatus = avatarStatus != null,
                        )
                        Spacer(Modifier.width(if (smallTitleSpace) 5.dp else 8.dp))
                    }
                    if (subtitleText == null) {
                        Text(
                            text = highlightedTitle,
                            modifier = Modifier.weight(1f),
                            style = if (brandMark && titleHighlight == null) {
                                // The wordmark carries the v3 iris gradient; every
                                // other header title stays a flat on-surface colour.
                                MaterialTheme.typography.titleLarge.copy(
                                    brush = GagaTheme.brandGradient,
                                    fontWeight = FontWeight.ExtraBold,
                                )
                            } else {
                                MaterialTheme.typography.titleLarge.copy(
                                    fontWeight = if (brandMark) FontWeight.ExtraBold else FontWeight.Bold,
                                )
                            },
                            color = if (brandMark && titleHighlight == null) {
                                Color.Unspecified
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    } else {
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = title,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = subtitleText,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                }
                }
            },
            navigationIcon = {
                if (onBack != null) {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                }
            },
            actions = actions,
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = containerColor,
                titleContentColor = MaterialTheme.colorScheme.onSurface,
                navigationIconContentColor = MaterialTheme.colorScheme.onSurface,
                actionIconContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
            ),
        )
        if (showDivider) {
            HorizontalDivider(
                thickness = GagaDimens.hairline,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f),
            )
        }
    }
}
