package app.gagachat.feature.chat.presentation.components

import android.content.Intent
import android.net.Uri
import android.provider.ContactsContract
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.gagachat.core.model.Message
import app.gagachat.core.model.sharedContactAccountId
import app.gagachat.core.ui.component.GagaAvatar
import app.gagachat.feature.chat.presentation.SharedContactActionState

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SharedContactSheet(message: Message, currentUserId: String, action: SharedContactActionState,
    onDismiss: () -> Unit, onAdd: () -> Unit, onProfile: (String) -> Unit) {
    val context = LocalContext.current
    val account = message.sharedContactAccountId
    val name = message.contactName?.takeIf(String::isNotBlank) ?: "Shared contact"
    val phone = message.contactPhone?.takeIf(String::isNotBlank)
    var openError by remember(message.localId) { mutableStateOf<String?>(null) }
    fun open(intent: Intent) {
        openError = if (runCatching { context.startActivity(intent) }.isFailure) "No compatible app could open this action." else null
    }
    ModalBottomSheet(onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 24.dp).padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                GagaAvatar(imageUrl = message.thumbnailUrl?.takeIf { it.startsWith("https://") }, name = name, size = 64.dp)
                Column(Modifier.weight(1f)) {
                    Text(name, style = MaterialTheme.typography.headlineSmall)
                    Text(if (account != null) "Shared GaGa profile" else "Shared phone contact",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
            HorizontalDivider(Modifier.padding(vertical = 8.dp))
            Text("Phone number", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(phone ?: "Not shared", style = MaterialTheme.typography.bodyLarge)
            if (account != null) {
                Button(onClick = { onProfile(account) }, modifier = Modifier.fillMaxWidth()) { Text("View GaGa profile") }
                if (account != currentUserId) OutlinedButton(onClick = onAdd,
                    enabled = !action.isBusy && !action.isFriend && !action.requestSent, modifier = Modifier.fillMaxWidth()) {
                    Text(when { action.isBusy -> "Sending request…"; action.isFriend -> "Already in your friends";
                        action.requestSent -> "Friend request sent"; else -> "Add to GaGa friends" })
                }
                Text("Adding a GaGa friend sends a request for them to accept.", style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            if (phone != null) {
                OutlinedButton(onClick = { open(Intent(Intent.ACTION_INSERT_OR_EDIT).apply {
                    type = ContactsContract.Contacts.CONTENT_ITEM_TYPE
                    putExtra(ContactsContract.Intents.Insert.NAME, name)
                    putExtra(ContactsContract.Intents.Insert.PHONE, phone)
                }) }, modifier = Modifier.fillMaxWidth()) { Text("Add to phone contacts") }
                TextButton(onClick = { open(Intent(Intent.ACTION_DIAL, Uri.parse("tel:${Uri.encode(phone)}"))) },
                    modifier = Modifier.fillMaxWidth()) { Text("Open phone dialer") }
            } else if (account == null) Text("This card contains a name only. Ask the sender to share a GaGa profile or phone number.",
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            action.message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            openError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            TextButton(onClick = onDismiss, modifier = Modifier.fillMaxWidth()) { Text("Close") }
        }
    }
}
