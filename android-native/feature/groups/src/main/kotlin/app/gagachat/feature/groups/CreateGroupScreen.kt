package app.gagachat.feature.groups

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.gagachat.core.model.CircleType
import app.gagachat.core.model.GroupDraftRules
import app.gagachat.core.ui.component.*

@Composable
fun CreateGroupScreen(onCreated: (String) -> Unit, onBack: () -> Unit,
    viewModel: CreateGroupViewModel = hiltViewModel()) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var query by rememberSaveable { mutableStateOf("") }
    val filtered = remember(state.friends, query) {
        val q = query.trim()
        state.friends.filter { q.isBlank() || it.user.displayLabel.contains(q, true) || it.user.username?.contains(q, true) == true }
    }
    BackHandler(enabled = state.isCreating) { }
    GagaScaffold(title = "New group", onBack = { if (!state.isCreating) onBack() }, actions = {
        GagaTextButton(text = if (state.isCreating) "Creating…" else "Create",
            onClick = { viewModel.create(onCreated) }, enabled = state.name.isNotBlank() && !state.isCreating)
    }) { padding ->
        LazyColumn(Modifier.fillMaxSize().padding(padding).imePadding(),
            contentPadding = PaddingValues(bottom = 24.dp)) {
            item {
                if (state.isCreating) LinearProgressIndicator(Modifier.fillMaxWidth())
                Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        Surface(shape = MaterialTheme.shapes.large, color = MaterialTheme.colorScheme.primaryContainer) {
                            Box(Modifier.size(64.dp), contentAlignment = Alignment.Center) {
                                Icon(Icons.Outlined.Groups, null, Modifier.size(32.dp), tint = MaterialTheme.colorScheme.onPrimaryContainer)
                            }
                        }
                        Column(Modifier.weight(1f)) {
                            Text("Bring your people together", style = MaterialTheme.typography.titleMedium)
                            Text("You will be the group owner.", style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    OutlinedTextField(state.name, viewModel::onNameChange, Modifier.fillMaxWidth(),
                        label = { Text("Group name") }, singleLine = true, enabled = !state.isCreating,
                        supportingText = { Text("${state.name.length}/${GroupDraftRules.MAX_NAME}") })
                    OutlinedTextField(state.description, viewModel::onDescriptionChange, Modifier.fillMaxWidth(),
                        label = { Text("Description · optional") }, minLines = 2, maxLines = 4, enabled = !state.isCreating,
                        supportingText = { Text("${state.description.length}/${GroupDraftRules.MAX_DESCRIPTION}") })
                    Text("Circle type", style = MaterialTheme.typography.titleSmall)
                    Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        CircleType.entries.forEach { type -> FilterChip(state.circleType == type,
                            onClick = { viewModel.onCircleTypeChange(type) }, label = { Text(type.label) }, enabled = !state.isCreating) }
                    }
                    Text("Next, customize the group photo and member settings.", style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    HorizontalDivider()
                    Text("Add people · ${state.selectedIds.size}/${GroupDraftRules.MAX_INVITEES}", style = MaterialTheme.typography.titleSmall)
                    if (state.selectedIds.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        state.friends.filter { it.user.id in state.selectedIds }.forEach { friend ->
                            InputChip(selected = true, onClick = { viewModel.toggleMember(friend.user.id) }, enabled = !state.isCreating,
                                label = { Text(friend.user.displayLabel + " ×") })
                        }
                    }
                    GagaSearchBar(query, { query = it }, placeholder = "Search name or username")
                    if (state.isLoadingFriends) LinearProgressIndicator(Modifier.fillMaxWidth())
                    state.friendsError?.let { error ->
                        Text(error, color = MaterialTheme.colorScheme.error)
                        TextButton(onClick = viewModel::refreshFriends, enabled = !state.isCreating) { Text("Retry loading people") }
                    }
                    state.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            }
            items(filtered, key = { it.user.id }) { friend ->
                GagaListRow(title = friend.user.displayLabel, subtitle = friend.user.username?.let { "@$it" },
                    avatar = { GagaAvatar(imageUrl = friend.user.avatar, name = friend.user.displayLabel) },
                    trailing = { Checkbox(friend.user.id in state.selectedIds, onCheckedChange = { viewModel.toggleMember(friend.user.id) }, enabled = !state.isCreating) },
                    onClick = { viewModel.toggleMember(friend.user.id) })
            }
            if (filtered.isEmpty() && !state.isLoadingFriends && state.friendsError == null) item {
                Text(if (query.isBlank()) "No friends to add yet. You can add members after creating the group." else "No matching people.",
                    Modifier.padding(20.dp), color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }
    }
}
