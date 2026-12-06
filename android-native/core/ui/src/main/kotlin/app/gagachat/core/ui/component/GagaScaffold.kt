package app.gagachat.core.ui.component

import androidx.compose.material3.MaterialTheme
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import app.gagachat.core.model.UserStatus

/**
 * The snackbar host owned by the nearest [GagaScaffold]. Screens and shared
 * components can post confirmations without threading a [SnackbarHostState]
 * through every call site; when a screen supplies its own host that one wins.
 */
val LocalGagaSnackbar = staticCompositionLocalOf<SnackbarHostState?> { null }

/**
 * Thin wrapper over Material 3 [Scaffold] that standardises the top bar and
 * snackbar host across every feature screen. Keeps edge-to-edge insets handling
 * in one place so screens never forget to consume system bars.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GagaScaffold(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    brandMark: Boolean = false,
    compactHeader: Boolean = false,
    titleHighlight: String? = null,
    avatarUrl: String? = null,
    avatarStatus: UserStatus? = null,
    avatarSize: Dp? = null,
    minHeaderHeight: Dp? = null,
    onTitleClick: (() -> Unit)? = null,
    showTopBarDivider: Boolean = title.isNotBlank() || onBack != null,
    snackbarHostState: SnackbarHostState? = null,
    actions: @Composable RowScope.() -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    showTopBar: Boolean = true,
    content: @Composable (PaddingValues) -> Unit,
) {
    val fallbackSnackbar = remember { SnackbarHostState() }
    val host = snackbarHostState ?: fallbackSnackbar
    CompositionLocalProvider(LocalGagaSnackbar provides host) {
    Scaffold(
        modifier = modifier,
        containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (showTopBar) GagaTopAppBar(
                title = title,
                subtitle = subtitle,
                onBack = onBack,
                brandMark = brandMark,
                compactHeader = compactHeader,
                titleHighlight = titleHighlight,
                avatarUrl = avatarUrl,
                avatarStatus = avatarStatus,
                avatarSize = avatarSize,
                minHeaderHeight = minHeaderHeight,
                onTitleClick = onTitleClick,
                showDivider = showTopBarDivider,
                actions = actions,
            )
        },
        snackbarHost = { SnackbarHost(host) },
        floatingActionButton = floatingActionButton,
        bottomBar = bottomBar,
        content = content,
    )
    }
}
