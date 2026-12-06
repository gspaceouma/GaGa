package app.gagachat.core.ui.component

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.ListItem
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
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
    }
}
