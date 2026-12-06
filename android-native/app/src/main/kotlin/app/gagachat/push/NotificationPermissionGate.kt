package app.gagachat.push

import android.Manifest
import android.content.Context
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.ViewModel
import app.gagachat.core.common.system.NotificationPermission
import app.gagachat.core.data.preferences.NotificationPromptPreferences
import app.gagachat.core.ui.theme.GagaTheme
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * First-launch notification permission prompt (Master Spec \u00a78 \u2014 notifications).
 *
 * Android 13+ does not grant `POST_NOTIFICATIONS` at install time, so unless the
 * app asks, every message and incoming-call notification is silently dropped.
 * This gate asks once, the first time the app is opened, using an in-app
 * rationale dialog followed by the real system permission dialog \u2014 the pattern
 * Google Play recommends, because the system dialog alone gives no context.
 *
 * Behaviour:
 *  - Only runs on API 33+ and only when the permission is not already granted.
 *  - Shows at most once per install; the answer is persisted in
 *    [NotificationPromptPreferences] so a returning user is never nagged.
 *  - If the user permanently denies (or has muted notifications in Settings),
 *    the dialog switches to an "Open settings" action, since the system dialog
 *    can no longer be shown.
 *  - Re-checks on resume, so granting the permission from Settings makes the
 *    dialog disappear without a restart.
 */
@HiltViewModel
class NotificationPermissionViewModel @Inject constructor(
    @ApplicationContext private val context: Context,
    private val promptPreferences: NotificationPromptPreferences,
) : ViewModel() {

    data class State(
        /** Whether the rationale dialog should be on screen. */
        val visible: Boolean = false,
        /** True when the system dialog can no longer be shown \u2192 offer Settings. */
        val permanentlyDenied: Boolean = false,
        /** True once the initial check has finished (avoids a first-frame flash). */
        val resolved: Boolean = false,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    init {
        viewModelScope.launch { evaluate() }
    }

    /** Re-checks the permission, e.g. after returning from the system dialog. */
    fun refresh() {
        viewModelScope.launch { evaluate() }
    }

    private suspend fun evaluate() {
        if (!NotificationPermission.isRequired() || NotificationPermission.isGranted(context)) {
            _state.value = State(resolved = true)
            return
        }
        val alreadyShown = promptPreferences.promptShown.first()
        _state.value = if (alreadyShown) {
            State(resolved = true)
        } else {
            State(visible = true, resolved = true)
        }
    }

    /** Called with the result of the system permission dialog. */
    fun onPermissionResult(granted: Boolean) {
        viewModelScope.launch {
            promptPreferences.markPromptShown()
            _state.value = when {
                granted -> State(resolved = true)
                // Denied and the platform will not show the dialog again.
                !NotificationPermission.canAskAgain(context) ->
                    State(visible = true, permanentlyDenied = true, resolved = true)
                else -> State(resolved = true)
            }
        }
    }

    /** "Not now" \u2014 remember the answer so we do not ask again on every launch. */
    fun dismiss() {
        viewModelScope.launch {
            promptPreferences.markPromptShown()
            _state.value = State(resolved = true)
        }
    }
}

/**
 * Hosts the first-launch notification prompt. Place it once, near the root of
 * the composition, so it overlays whichever graph (auth, onboarding or main) is
 * on screen.
 */
@Composable
fun NotificationPermissionGate(
    viewModel: NotificationPermissionViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted -> viewModel.onPermissionResult(granted) }

    // Returning from Settings should clear the dialog if the user enabled them.
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) viewModel.refresh()
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    if (!state.visible) return

    val permanentlyDenied = state.permanentlyDenied

    AlertDialog(
        onDismissRequest = { viewModel.dismiss() },
        icon = {
            Box(
                modifier = Modifier
                    .size(48.dp)
                    .clip(CircleShape)
                    .background(GagaTheme.accents.amber.copy(alpha = 0.16f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Outlined.NotificationsActive,
                    contentDescription = null,
                    tint = GagaTheme.accents.amber,
                    modifier = Modifier.size(26.dp),
                )
            }
        },
        title = {
            Text(
                text = if (permanentlyDenied) "Notifications are off" else "Turn on notifications",
                style = MaterialTheme.typography.titleLarge,
            )
        },
        text = {
            Text(
                text = if (permanentlyDenied) {
                    "Notifications are turned off for GaGa. Open your device settings and allow " +
                        "notifications so you never miss a message or an incoming call."
                } else {
                    "GaGa needs notifications to alert you about new messages and incoming calls, " +
                        "even when the app is closed. You can change this any time in settings."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        },
        confirmButton = {
            TextButton(
                onClick = {
                    if (permanentlyDenied) {
                        NotificationPermission.openSettings(context)
                        viewModel.dismiss()
                    } else {
                        launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
                    }
                },
            ) {
                Text(if (permanentlyDenied) "Open settings" else "Allow")
            }
        },
        dismissButton = {
            TextButton(onClick = { viewModel.dismiss() }) {
                Text("Not now")
            }
        },
        containerColor = MaterialTheme.colorScheme.surface,
        titleContentColor = MaterialTheme.colorScheme.onSurface,
        textContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
