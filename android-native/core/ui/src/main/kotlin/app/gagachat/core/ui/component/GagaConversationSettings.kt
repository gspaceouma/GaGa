package app.gagachat.core.ui.component

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics

/** Per-account settings shared by direct and group conversation information. */
@Composable
fun GagaConversationSettings(
    isPinned: Boolean,
    isMuted: Boolean,
    enabled: Boolean,
    onPinnedChange: (Boolean) -> Unit,
    onMutedChange: (Boolean) -> Unit,
    /**
     * Per-chat disappearing override in seconds: `null` inherits the account
     * default, `0` disables expiry for this chat. Passing a null callback hides
     * the row entirely, so screens that have not wired the server RPC yet are
     * not offered a control that cannot be saved.
     */
    disappearingSeconds: Int? = null,
    disappearingEnabled: Boolean = false,
    onDisappearingChange: ((Int?) -> Unit)? = null,
    /**
     * Announcements-only mode for a group. Hidden when the callback is null
     * (direct chats never show it); [announcementsEnabled] is separate from
     * [enabled] because only owners and admins may change it while every member
     * may still pin or mute.
     */
    announcementsOnly: Boolean = false,
    announcementsEnabled: Boolean = false,
    onAnnouncementsChange: ((Boolean) -> Unit)? = null,
    /**
     * Opens the per-conversation notification screen (sound, vibration,
     * previews, timed mute, mentions-only). Hidden when null so a screen that
     * cannot navigate there never shows a dead row.
     */
    onOpenNotificationSettings: (() -> Unit)? = null,
    /** Short summary of the per-chat overrides, e.g. "Custom sound · Muted 1 h". */
    notificationSummary: String? = null,
) {
    Column {
        ListItem(
            headlineContent = { Text("Mute notifications") },
            supportingContent = { Text("Only changes notifications for your account") },
            trailingContent = {
                Switch(checked = isMuted, onCheckedChange = onMutedChange, enabled = enabled,
                    modifier = Modifier.semantics { contentDescription = "Mute notifications" })
            },
        )
        ListItem(
            headlineContent = { Text("Pin to top") },
            supportingContent = { Text("Keep this conversation at the top of Chats") },
            trailingContent = {
                Switch(checked = isPinned, onCheckedChange = onPinnedChange, enabled = enabled,
                    modifier = Modifier.semantics { contentDescription = "Pin to top" })
            },
        )
        if (onOpenNotificationSettings != null) {
            ListItem(
                headlineContent = { Text("Custom notifications") },
                supportingContent = {
                    Text(
                        notificationSummary
                            ?: "Sound, vibration, previews and mute for this chat",
                    )
                },
                modifier = Modifier
                    .testTag("chat-notification-settings-row")
                    .clickable(enabled = enabled, onClick = onOpenNotificationSettings),
            )
        }
        if (onDisappearingChange != null) {
            DisappearingOverrideRow(
                seconds = disappearingSeconds,
                enabled = disappearingEnabled,
                onChange = onDisappearingChange,
            )
        }
        if (onAnnouncementsChange != null) {
            ListItem(
                headlineContent = { Text("Announcements only") },
                supportingContent = {
                    Text(
                        if (announcementsOnly) "Only owners and admins can post"
                        else "Everyone in this group can post",
                    )
                },
                trailingContent = {
                    Switch(
                        checked = announcementsOnly,
                        onCheckedChange = onAnnouncementsChange,
                        enabled = announcementsEnabled,
                        modifier = Modifier.semantics { contentDescription = "Announcements only" },
                    )
                },
                modifier = Modifier.testTag("group-announcements-row"),
            )
        }
    }
}

/**
 * Disappearing-message duration for one conversation.
 *
 * The five options map 1:1 onto the values the server accepts, so the UI can
 * never send a duration the trigger would ignore. "Account default" is the
 * inherit state (`null`), which is why it is offered first rather than being
 * implied by an unset switch.
 */
@Composable
private fun DisappearingOverrideRow(
    seconds: Int?,
    enabled: Boolean,
    onChange: (Int?) -> Unit,
) {
    var picking by remember { mutableStateOf(false) }
    ListItem(
        headlineContent = { Text("Disappearing messages") },
        supportingContent = { Text(disappearingLabel(seconds)) },
        modifier = Modifier
            .testTag("chat-disappearing-row")
            .clickable(enabled = enabled) { picking = true },
    )
    if (picking) {
        AlertDialog(
            onDismissRequest = { picking = false },
            title = { Text("Disappearing messages") },
            text = {
                Column {
                    Text("New messages in this chat disappear after the selected time. This overrides your account default.")
                    DISAPPEARING_OPTIONS.forEach { (label, value) ->
                        TextButton(
                            onClick = {
                                picking = false
                                onChange(value)
                            },
                            enabled = enabled,
                        ) { Text(if (value == seconds) "\u2713 $label" else label) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { picking = false }) { Text("Cancel") }
            },
        )
    }
}

private fun disappearingLabel(seconds: Int?): String = when (seconds) {
    null -> "Account default"
    0 -> "Off"
    86400 -> "24 hours"
    604800 -> "7 days"
    7776000 -> "90 days"
    else -> "Account default"
}

/** Ordered exactly as shown in the picker; the second element is the wire value. */
private val DISAPPEARING_OPTIONS: List<Pair<String, Int?>> = listOf(
    "Account default" to null,
    "Off" to 0,
    "24 hours" to 86400,
    "7 days" to 604800,
    "90 days" to 7776000,
)
