package app.gagachat.feature.chat.presentation

import android.app.Activity
import android.content.Intent
import android.media.RingtoneManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.outlined.NotificationsActive
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Vibration
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.gagachat.core.model.ChatNotificationSettings
import app.gagachat.core.model.NotificationPreviewOverride
import app.gagachat.core.model.NotificationSoundMode
import app.gagachat.core.model.NotificationVibration
import app.gagachat.core.model.QuietHoursPolicy
import app.gagachat.core.ui.component.GagaDivider
import app.gagachat.core.ui.component.GagaScaffold
import app.gagachat.core.ui.component.GagaSectionHeader
import app.gagachat.core.ui.component.GagaSettingsRow
import app.gagachat.core.ui.theme.GagaDimens

/**
 * Per-chat notification preferences (P1 in the release backlog).
 *
 * Everything here is resolved by `NotificationDeliveryPolicy` at delivery time,
 * so a change takes effect on the very next push without touching the server.
 * The account-level switches in Settings > Notifications still win: this screen
 * can only ever make a chat quieter, never louder than the account allows.
 */
@Composable
fun ChatNotificationSettingsScreen(
    onBack: () -> Unit,
    viewModel: ChatNotificationSettingsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var openDialog by remember { mutableStateOf<String?>(null) }

    // RingtoneManager hands back a content:// URI that only this app may read.
    // The grant must be persisted or the notification channel loses the tone
    // after a reboot, which is exactly the "custom sound silently reverts" bug
    // users report on Samsung and Xiaomi builds.
    val pickTone = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartActivityForResult(),
    ) { result ->
        if (result.resultCode != Activity.RESULT_OK) return@rememberLauncherForActivityResult
        @Suppress("DEPRECATION")
        val picked = result.data?.getParcelableExtra<Uri>(RingtoneManager.EXTRA_RINGTONE_PICKED_URI)
            ?: return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.takePersistableUriPermission(
                picked,
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
        viewModel.setSoundMode(NotificationSoundMode.CUSTOM, picked.toString())
    }

    fun launchTonePicker(existing: String?) {
        val intent = Intent(RingtoneManager.ACTION_RINGTONE_PICKER).apply {
            putExtra(RingtoneManager.EXTRA_RINGTONE_TYPE, RingtoneManager.TYPE_NOTIFICATION)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_DEFAULT, false)
            putExtra(RingtoneManager.EXTRA_RINGTONE_SHOW_SILENT, false)
            putExtra(RingtoneManager.EXTRA_RINGTONE_TITLE, "Message tone")
            existing?.let { putExtra(RingtoneManager.EXTRA_RINGTONE_EXISTING_URI, Uri.parse(it)) }
        }
        runCatching { pickTone.launch(intent) }
    }

    val settings = state.settings

    GagaScaffold(
        title = "Notifications",
        subtitle = state.title.takeIf { it.isNotBlank() },
        onBack = onBack,
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).verticalScroll(rememberScrollState()),
        ) {
            GagaSectionHeader(if (state.isGroup) "This group" else "This chat")

            GagaSettingsRow(
                title = "Message sound",
                subtitle = soundLabel(settings),
                leadingIcon = Icons.Outlined.NotificationsActive,
                onClick = { openDialog = DIALOG_SOUND },
            )
            GagaDivider()
            GagaSettingsRow(
                title = "Vibration",
                subtitle = vibrationLabel(settings.vibration),
                leadingIcon = Icons.Outlined.Vibration,
                onClick = { openDialog = DIALOG_VIBRATION },
            )
            GagaDivider()
            GagaSettingsRow(
                title = "Message preview",
                subtitle = previewLabel(settings.preview),
                leadingIcon = Icons.Outlined.VisibilityOff,
                onClick = { openDialog = DIALOG_PREVIEW },
            )
            GagaDivider()
            GagaSettingsRow(
                title = "Mute for a while",
                subtitle = muteLabel(settings),
                leadingIcon = Icons.Outlined.Schedule,
                onClick = { openDialog = DIALOG_MUTE },
            )
            GagaDivider()
            GagaSettingsRow(
                title = "Mentions only",
                subtitle = if (settings.mentionsOnly) {
                    "Only @mentions and replies notify you here"
                } else {
                    "Every new message notifies you here"
                },
                leadingIcon = Icons.Outlined.Notifications,
                trailing = {
                    Switch(
                        checked = settings.mentionsOnly,
                        onCheckedChange = viewModel::setMentionsOnly,
                        modifier = Modifier.testTag("chat-mentions-only"),
                    )
                },
            )

            if (state.quietHours.enabled) {
                Text(
                    text = "Quiet hours are on (${QuietHoursPolicy.describe(state.quietHours)}). " +
                        if (state.quietHours.callsStillRing) {
                            "Messages stay silent during that window; calls still ring."
                        } else {
                            "Messages and calls stay silent during that window."
                        },
                    modifier = Modifier.padding(
                        horizontal = GagaDimens.space16,
                        vertical = GagaDimens.space8,
                    ),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

            if (!settings.isDefault) {
                GagaSectionHeader("Reset")
                GagaSettingsRow(
                    title = "Reset to account defaults",
                    subtitle = "Restore the sound, vibration, preview and mute settings from Settings > Notifications",
                    onClick = viewModel::reset,
                )
            }

            Text(
                text = "These preferences apply to this conversation on this device only. " +
                    "Android still controls the master notification permission, battery " +
                    "optimisation and Do Not Disturb.",
                modifier = Modifier.padding(
                    horizontal = GagaDimens.space16,
                    vertical = GagaDimens.space8,
                ),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }

    when (openDialog) {
        DIALOG_SOUND -> ChoiceDialog(
            title = "Message sound",
            options = NotificationSoundMode.entries.map { mode -> mode to soundModeLabel(mode, settings) },
            selected = settings.sound,
            onDismiss = { openDialog = null },
            onSelect = { mode ->
                openDialog = null
                if (mode == NotificationSoundMode.CUSTOM) {
                    launchTonePicker(settings.soundUri)
                } else {
                    viewModel.setSoundMode(mode)
                }
            },
        )
        DIALOG_VIBRATION -> ChoiceDialog(
            title = "Vibration",
            options = NotificationVibration.entries.map { it to vibrationLabel(it) },
            selected = settings.vibration,
            onDismiss = { openDialog = null },
            onSelect = { vibration ->
                openDialog = null
                viewModel.setVibration(vibration)
            },
        )
        DIALOG_PREVIEW -> ChoiceDialog(
            title = "Message preview",
            options = NotificationPreviewOverride.entries.map { it to previewLabel(it) },
            selected = settings.preview,
            onDismiss = { openDialog = null },
            onSelect = { preview ->
                openDialog = null
                viewModel.setPreview(preview)
            },
        )
        DIALOG_MUTE -> ChoiceDialog(
            title = "Mute for a while",
            options = MUTE_OPTIONS,
            selected = null,
            onDismiss = { openDialog = null },
            onSelect = { durationMs ->
                openDialog = null
                if (durationMs == null) viewModel.setMutedUntil(null) else viewModel.muteFor(durationMs)
            },
        )
    }
}

@Composable
private fun <T> ChoiceDialog(
    title: String,
    options: List<Pair<T, String>>,
    selected: T?,
    onDismiss: () -> Unit,
    onSelect: (T) -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column {
                options.forEach { (value, label) ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .selectable(
                                selected = value == selected,
                                onClick = { onSelect(value) },
                            ),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = value == selected, onClick = { onSelect(value) })
                        Text(
                            text = label,
                            modifier = Modifier.padding(start = GagaDimens.space8),
                            style = MaterialTheme.typography.bodyLarge,
                        )
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

private fun soundModeLabel(mode: NotificationSoundMode, settings: ChatNotificationSettings): String =
    when (mode) {
        NotificationSoundMode.DEFAULT -> "Account default"
        NotificationSoundMode.SILENT -> "Silent"
        NotificationSoundMode.CUSTOM -> {
            val name = settings.soundUri
                ?.substringAfterLast('/')
                ?.substringAfterLast(':')
                ?.takeIf { it.isNotBlank() }
            if (settings.sound == NotificationSoundMode.CUSTOM && name != null) "Custom: $name" else "Custom tone"
        }
    }

private fun soundLabel(settings: ChatNotificationSettings): String = when (settings.sound) {
    NotificationSoundMode.DEFAULT -> "Account default"
    NotificationSoundMode.SILENT -> "Silent"
    NotificationSoundMode.CUSTOM -> "Custom tone"
}

private fun vibrationLabel(vibration: NotificationVibration): String = when (vibration) {
    NotificationVibration.DEFAULT -> "Account default"
    NotificationVibration.OFF -> "Off"
    NotificationVibration.SHORT -> "Short buzz"
    NotificationVibration.LONG -> "Long buzz"
}

private fun previewLabel(preview: NotificationPreviewOverride): String = when (preview) {
    NotificationPreviewOverride.INHERIT -> "Use account setting"
    NotificationPreviewOverride.FULL -> "Show sender and message"
    NotificationPreviewOverride.SENDER_ONLY -> "Show sender only"
    NotificationPreviewOverride.NONE -> "Hide all content"
}

private fun muteLabel(settings: ChatNotificationSettings): String {
    val until = settings.mutedUntilEpochMs ?: return "Off"
    val remaining = until - System.currentTimeMillis()
    if (remaining <= 0L) return "Off"
    val minutes = remaining / 60_000L
    return when {
        minutes < 60 -> "Muted for ${minutes.coerceAtLeast(1)} min"
        minutes < 60 * 48 -> "Muted for ${minutes / 60} h"
        else -> "Muted for ${minutes / (60 * 24)} days"
    }
}

private const val DIALOG_SOUND = "sound"
private const val DIALOG_VIBRATION = "vibration"
private const val DIALOG_PREVIEW = "preview"
private const val DIALOG_MUTE = "mute"

/** `null` duration clears the mute. Order is shortest first, "Off" last. */
/**
 * Mute durations offered in the dialog.
 *
 * Order matters: [ChoiceDialog] takes `List<Pair<T, String>>` — the *value*
 * first and the label second — so these pairs are `durationMillis to label`.
 * `null` means "turn the mute off".
 */
private val MUTE_OPTIONS: List<Pair<Long?, String>> = listOf(
    60L * 60_000L to "1 hour",
    8L * 60L * 60_000L to "8 hours",
    24L * 60L * 60_000L to "24 hours",
    7L * 24L * 60L * 60_000L to "1 week",
    null to "Off",
)
