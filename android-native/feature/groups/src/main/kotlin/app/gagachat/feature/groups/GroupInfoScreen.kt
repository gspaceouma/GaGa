package app.gagachat.feature.groups

import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.outlined.Edit
import androidx.compose.material.icons.filled.Groups
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.gagachat.core.model.CircleTool
import app.gagachat.core.model.CircleType
import app.gagachat.core.model.Group
import app.gagachat.core.model.GroupAccess
import app.gagachat.core.model.GroupMember
import app.gagachat.core.model.searchMembers
import app.gagachat.core.model.accessFor
import app.gagachat.core.model.canRemoveMember
import app.gagachat.core.ui.component.GagaAvatar
import app.gagachat.core.ui.component.GagaConversationSettings
import app.gagachat.core.ui.component.GagaAvatarPicker
import app.gagachat.core.ui.component.GagaListRow
import app.gagachat.core.ui.component.GagaPrimaryButton
import app.gagachat.core.ui.component.GagaScaffold
import app.gagachat.core.ui.component.GagaSecondaryButton
import app.gagachat.core.ui.component.GagaSectionHeader
import app.gagachat.core.ui.component.GagaTextField
import app.gagachat.core.ui.state.GagaStateHost
import app.gagachat.core.ui.state.dataOrNull
import app.gagachat.core.ui.theme.GagaDimens
import kotlinx.coroutines.launch

/** Group detail screen (Master Spec §C): members, add/remove, leave/delete/edit. */
@Composable
fun GroupInfoScreen(
    onLeft: () -> Unit,
    onBack: () -> Unit,
    onOpenConversation: (String) -> Unit,
    onOpenEvents: (String) -> Unit = {},
    onOpenNotificationSettings: (String) -> Unit = {},
    viewModel: GroupInfoViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val friends by viewModel.friends.collectAsStateWithLifecycle()
    val action by viewModel.action.collectAsStateWithLifecycle()
    val conversation by viewModel.conversation.collectAsStateWithLifecycle()
    val me = viewModel.currentUserId
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    var showEdit by remember { mutableStateOf(false) }
    var showDeleteConfirm by remember { mutableStateOf(false) }
    var showLeaveConfirm by rememberSaveable { mutableStateOf(false) }
    var memberQuery by rememberSaveable { mutableStateOf("") }
    var showAllMembers by rememberSaveable { mutableStateOf(false) }
    var selectedMemberId by rememberSaveable { mutableStateOf<String?>(null) }
    var pendingRemoveId by rememberSaveable { mutableStateOf<String?>(null) }
    var showAddMembers by rememberSaveable { mutableStateOf(false) }
    var friendQuery by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(action.errorMessage) {
        action.errorMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessages()
        }
    }
    LaunchedEffect(action.noticeMessage) {
        action.noticeMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessages()
        }
    }

    val group = state.dataOrNull()
    val access = group?.accessFor(me)

    GagaScaffold(
        title = "Group info",
        onBack = onBack,
        snackbarHostState = snackbarHostState,
        actions = {
            if (access?.canEdit == true) {
                GroupOverflowMenu(
                    canDelete = access.canDelete,
                    onEdit = { showEdit = true },
                    onDelete = { showDeleteConfirm = true },
                )
            }
        },
    ) { padding ->
        GagaStateHost(
            state = state,
            modifier = Modifier.fillMaxSize().padding(padding),
            onRetry = viewModel::refresh,
        ) { group ->
            val access = group.accessFor(me)
            val memberIds = group.members.map { it.userId }.toSet()
            val addable = friends.filter { !memberIds.contains(it.user.id) }

            LazyColumn(modifier = Modifier.fillMaxSize()) {
                item {
                    GroupHeader(group, access)
                    if (access.isMember) {
                        GagaPrimaryButton(
                            text = "Open group chat",
                            onClick = { onOpenConversation(group.id) },
                            modifier = Modifier.padding(horizontal = GagaDimens.space16),
                            leadingIcon = Icons.AutoMirrored.Outlined.Chat,
                        )
                        CircleToolTray(
                            circleType = group.circleType,
                            onToolClick = { tool ->
                                if (tool == CircleTool.EVENTS && CircleToolCatalog.isReady(tool)) {
                                    onOpenEvents(group.id)
                                } else {
                                    scope.launch {
                                        snackbarHostState.showSnackbar(CircleToolCatalog.soonMessage(tool))
                                    }
                                }
                            },
                        )
                    }
                }
                item {
                    GagaSectionHeader("Chat settings")
                    GagaConversationSettings(
                        isPinned = conversation?.isPinned ?: false,
                        isMuted = conversation?.isMuted ?: false,
                        enabled = conversation != null && access.isMember && !action.isBusy && !action.isUploadingAvatar,
                        onPinnedChange = viewModel::setPinned,
                        onMutedChange = viewModel::setMuted,
                        announcementsOnly = group.announcementsOnly,
                        announcementsEnabled = access.canManageMembers && !action.isBusy,
                        onAnnouncementsChange = viewModel::setAnnouncements,
                        onOpenNotificationSettings = {
                            onOpenNotificationSettings(conversation?.id ?: group.id)
                        },
                    )
                    GagaSectionHeader("Members (${group.memberCount})")
                    OutlinedTextField(
                        value = memberQuery,
                        onValueChange = { memberQuery = it },
                        label = { Text("Search group members") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = GagaDimens.space16),
                    )
                    Spacer(Modifier.height(GagaDimens.space12))
                }
                val matchingMembers = group.searchMembers(memberQuery, me)
                if (memberQuery.isNotBlank() || showAllMembers) {
                    if (matchingMembers.isEmpty()) item {
                        Text("No members found", modifier = Modifier.padding(GagaDimens.space16))
                    }
                    items(matchingMembers, key = { it.id }) { member ->
                        GagaListRow(
                            title = memberLabel(member, me),
                            subtitle = member.role.name.lowercase().replaceFirstChar { it.uppercase() },
                            avatar = { GagaAvatar(imageUrl = member.avatar, name = memberLabel(member, me)) },
                            modifier = Modifier.clickable(onClickLabel = "View member details") { selectedMemberId = member.userId },
                        )
                    }
                } else {
                    items(group.members.take(12).chunked(4), key = { it.first().id }) { row ->
                        Row(Modifier.fillMaxWidth().padding(horizontal = GagaDimens.space12)) {
                            row.forEach { member ->
                                Column(
                                    modifier = Modifier.weight(1f)
                                        .clickable(onClickLabel = "View member details") { selectedMemberId = member.userId }
                                        .padding(horizontal = 4.dp, vertical = 12.dp),
                                    horizontalAlignment = Alignment.CenterHorizontally,
                                ) {
                                    GagaAvatar(imageUrl = member.avatar, name = memberLabel(member, me), size = 52.dp)
                                    Spacer(Modifier.height(4.dp))
                                    Text(memberLabel(member, me), style = MaterialTheme.typography.bodySmall,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                }
                            }
                            repeat(4 - row.size) { Spacer(Modifier.weight(1f)) }
                        }
                    }
                }
                if (memberQuery.isBlank() && group.members.isNotEmpty()) item {
                    TextButton(onClick = { showAllMembers = !showAllMembers }, modifier = Modifier.fillMaxWidth()) {
                        Text(if (showAllMembers) "Show member preview" else "View all ${group.memberCount} members")
                    }
                }
                group.members.firstOrNull { it.userId == me && it.joinedAt > 0 }?.let { membership ->
                    item {
                        GagaListRow(title = "You joined", subtitle = java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM)
                            .format(java.util.Date(membership.joinedAt)))
                    }
                }
                if (access.canManageMembers && addable.isNotEmpty()) {
                    item {
                        TextButton(onClick = { showAddMembers = !showAddMembers }, modifier = Modifier.fillMaxWidth()) {
                            Text(if (showAddMembers) "Hide available contacts" else "Add members")
                        }
                    }
                    if (showAddMembers) {
                        item {
                            OutlinedTextField(value = friendQuery, onValueChange = { friendQuery = it },
                                label = { Text("Search your contacts") }, singleLine = true,
                                modifier = Modifier.fillMaxWidth().padding(horizontal = GagaDimens.space16))
                        }
                        val matchingFriends = addable.filter {
                            it.user.displayLabel.contains(friendQuery.trim(), ignoreCase = true) ||
                                it.user.username?.contains(friendQuery.trim(), ignoreCase = true) == true
                        }
                        if (matchingFriends.isEmpty()) item {
                            Text("No contacts found", modifier = Modifier.padding(GagaDimens.space16))
                        }
                        items(matchingFriends, key = { it.user.id }) { friend ->
                            GagaListRow(
                                title = friend.user.displayLabel,
                                subtitle = friend.user.username?.let { "@$it" },
                                avatar = { GagaAvatar(imageUrl = friend.user.avatar, name = friend.user.displayLabel) },
                                trailing = {
                                    IconButton(enabled = !action.isBusy && !action.isUploadingAvatar,
                                        onClick = { viewModel.addMembers(listOf(friend.user.id)) }) {
                                        Icon(Icons.Outlined.PersonAdd, contentDescription = "Add ${friend.user.displayLabel} to group",
                                            tint = MaterialTheme.colorScheme.primary)
                                    }
                                },
                            )
                        }
                    }
                }

                item {
                    Spacer(Modifier.height(GagaDimens.space16))
                    if (access.canLeave) GagaSecondaryButton(
                        enabled = !action.isBusy && !action.isUploadingAvatar,
                        text = "Leave group",
                        onClick = { showLeaveConfirm = true },
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = GagaDimens.space16),
                    )
                    Spacer(Modifier.height(GagaDimens.space24))
                }
            }
        }
    }

    val selectedMember = group?.members?.firstOrNull { it.userId == selectedMemberId }
    if (selectedMember != null) {
        AlertDialog(
            onDismissRequest = { selectedMemberId = null },
            title = { Text(memberLabel(selectedMember, me)) },
            text = { Column {
                Text(selectedMember.role.name.lowercase().replaceFirstChar { it.uppercase() })
                if (selectedMember.joinedAt > 0) Text("Joined " + java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM)
                    .format(java.util.Date(selectedMember.joinedAt)))
                if (group?.canRemoveMember(me, selectedMember.userId) == true) TextButton(
                    enabled = !action.isBusy && !action.isUploadingAvatar,
                    onClick = { pendingRemoveId = selectedMember.userId; selectedMemberId = null },
                ) { Text("Remove from group", color = MaterialTheme.colorScheme.error) }
            } },
            confirmButton = { TextButton(onClick = { selectedMemberId = null }) { Text("Close") } },
        )
    }
    val pendingRemove = group?.members?.firstOrNull { it.userId == pendingRemoveId }
    if (pendingRemove != null) {
        AlertDialog(
            onDismissRequest = { pendingRemoveId = null },
            title = { Text("Remove member?") },
            text = { Text("Remove ${memberLabel(pendingRemove, me)} from this group? They will lose access to new group messages.") },
            confirmButton = { TextButton(enabled = !action.isBusy && !action.isUploadingAvatar, onClick = {
                pendingRemoveId = null
                viewModel.removeMember(pendingRemove.userId)
            }) { Text("Remove", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { pendingRemoveId = null }) { Text("Cancel") } },
        )
    }
    if (showLeaveConfirm) {
        AlertDialog(
            onDismissRequest = { showLeaveConfirm = false },
            title = { Text("Leave group?") },
            text = { Text("You will stop receiving messages from this group. A member will need to invite you to join again.") },
            confirmButton = { TextButton(enabled = !action.isBusy && !action.isUploadingAvatar, onClick = {
                showLeaveConfirm = false
                viewModel.leave(onLeft)
            }) { Text("Leave group", color = MaterialTheme.colorScheme.error) } },
            dismissButton = { TextButton(onClick = { showLeaveConfirm = false }) { Text("Cancel") } },
        )
    }

    if (showEdit && group != null) {
        EditGroupDialog(
            group = group,
            isSaving = action.isBusy,
            isUploadingAvatar = action.isUploadingAvatar,
            onDismiss = { showEdit = false },
            onPickAvatar = { uri, onUploaded -> viewModel.uploadAvatar(uri, onUploaded) },
            onSave = { name, description, avatar, circleType ->
                viewModel.updateGroup(name, description, avatar, circleType) { showEdit = false }
            },
        )
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete group?") },
            text = { Text("This removes the group for everyone. This can't be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    showDeleteConfirm = false
                    viewModel.delete(onLeft)
                }) {
                    Text("Delete", color = MaterialTheme.colorScheme.error)
                }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
private fun GroupOverflowMenu(
    canDelete: Boolean,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    IconButton(onClick = { expanded = true }) {
        Icon(Icons.Filled.MoreVert, contentDescription = "More")
    }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
        DropdownMenuItem(
            text = { Text("Edit group") },
            leadingIcon = { Icon(Icons.Outlined.Edit, contentDescription = null) },
            onClick = { expanded = false; onEdit() },
        )
        if (canDelete) DropdownMenuItem(
            text = { Text("Delete group") },
            leadingIcon = { Icon(Icons.Filled.Delete, contentDescription = null) },
            onClick = { expanded = false; onDelete() },
        )
    }
}

@Composable
private fun EditGroupDialog(
    group: Group,
    isSaving: Boolean,
    isUploadingAvatar: Boolean,
    onDismiss: () -> Unit,
    onPickAvatar: (Uri, (String) -> Unit) -> Unit,
    onSave: (name: String, description: String?, avatar: String?, circleType: CircleType) -> Unit,
) {
    var name by remember { mutableStateOf(group.name) }
    var description by remember { mutableStateOf(group.description.orEmpty()) }
    var avatar by remember { mutableStateOf(group.avatar) }
    var circleType by remember { mutableStateOf(group.circleType) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Edit group") },
        text = {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                GagaAvatarPicker(
                    imageUrl = avatar,
                    name = name,
                    isUploading = isUploadingAvatar,
                    onImagePicked = { uri -> onPickAvatar(uri) { url -> avatar = url } },
                )
                Spacer(Modifier.height(GagaDimens.space16))
                GagaTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = "Group name",
                )
                Spacer(Modifier.height(GagaDimens.space12))
                GagaTextField(
                    value = description,
                    onValueChange = { description = it },
                    label = "Description",
                    singleLine = false,
                )
                Spacer(Modifier.height(GagaDimens.space12))
                Text(
                    text = "Circle type",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.fillMaxWidth(),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(GagaDimens.space8),
                ) {
                    CircleType.entries.forEach { type ->
                        FilterChip(
                            selected = circleType == type,
                            onClick = { circleType = type },
                            label = { Text(type.label) },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                onClick = { onSave(name, description, avatar, circleType) },
                enabled = !isSaving && name.isNotBlank(),
            ) {
                Text(if (isSaving) "Saving…" else "Save")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun GroupHeader(group: Group, access: GroupAccess) {
    androidx.compose.material3.Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = GagaDimens.space16, vertical = GagaDimens.space12),
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(GagaDimens.space16),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            GagaAvatar(imageUrl = group.avatar, name = group.name, size = 88.dp)
            Spacer(Modifier.height(GagaDimens.space12))
            Text(
                text = group.name,
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            group.description?.takeIf { it.isNotBlank() }?.let { description ->
                Spacer(Modifier.height(GagaDimens.space4))
                Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = androidx.compose.ui.text.style.TextAlign.Center,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            Spacer(Modifier.height(GagaDimens.space12))
            FlowRow(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(
                    GagaDimens.space8,
                    Alignment.CenterHorizontally,
                ),
                verticalArrangement = Arrangement.spacedBy(GagaDimens.space8),
            ) {
                androidx.compose.material3.Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        "${group.circleType.label} circle",
                        modifier = Modifier.padding(horizontal = GagaDimens.space12, vertical = GagaDimens.space8),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                androidx.compose.material3.Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.secondaryContainer,
                ) {
                    Text(
                        "${group.memberCount} members",
                        modifier = Modifier.padding(horizontal = GagaDimens.space12, vertical = GagaDimens.space8),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                    )
                }
                val roleLabel = when {
                    access.isOwner -> "Owner"
                    access.canManageMembers -> "Admin"
                    else -> null
                }
                if (roleLabel != null) {
                    androidx.compose.material3.Surface(
                        shape = MaterialTheme.shapes.small,
                        color = MaterialTheme.colorScheme.primaryContainer,
                    ) {
                        Text(
                            "Your role: $roleLabel",
                            modifier = Modifier.padding(horizontal = GagaDimens.space12, vertical = GagaDimens.space8),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                            maxLines = 1,
                        )
                    }
                }
            }
            if (group.circleType.tools.isNotEmpty()) {
                Spacer(Modifier.height(GagaDimens.space8))
                Text(
                    text = group.circleType.tools.joinToString("  ·  ") { it.label },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

private fun memberLabel(member: GroupMember, currentUserId: String): String =
    member.displayName?.takeIf { it.isNotBlank() } ?: if (member.userId == currentUserId) "You" else "Member"
