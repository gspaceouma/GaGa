package app.gagachat.feature.home.presentation

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Chat
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Notifications
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material.icons.outlined.PersonAdd
import androidx.compose.material.icons.outlined.QrCode
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.outlined.Archive
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.gagachat.core.model.Conversation
import app.gagachat.core.ui.i18n.LocalGagaStrings
import app.gagachat.core.ui.component.GagaEmptyState
import app.gagachat.core.ui.component.GagaErrorState
import app.gagachat.core.ui.component.GagaLoading
import app.gagachat.core.ui.component.GagaScaffold
import app.gagachat.core.ui.component.GagaSearchBar
import app.gagachat.core.ui.theme.GagaDimens
import app.gagachat.core.ui.theme.GagaTheme
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch

/**
 * Presentation-only filters. Conversation ordering and privacy remain owned by
 * HomeViewModel and ConversationRepository; these tabs never mutate messages.
 */
internal enum class ChatInboxFilter(val label: String) {
    ALL("All"),
    UNREAD("Unread"),
    PINNED("Pinned"),
    GROUPS("Groups"),
    ARCHIVED("Archived"),
}

/** One source of truth for all inbox filters (including archived). */
internal fun filterInboxConversations(
    conversations: List<Conversation>,
    filter: ChatInboxFilter,
): List<Conversation> {
    val active = conversations.filterNot { it.isArchived }
    return when (filter) {
        ChatInboxFilter.ALL -> active
        ChatInboxFilter.UNREAD -> active.filter { it.unreadCount > 0 }
        ChatInboxFilter.PINNED -> active.filter { it.isPinned }
        ChatInboxFilter.GROUPS -> active.filter {
            it.type != app.gagachat.core.model.ConversationType.DIRECT
        }
        ChatInboxFilter.ARCHIVED -> conversations.filter { it.isArchived }
    }
}

/**
 * Two tappable shortcuts that sit directly under the inbox search field, exactly
 * where the design places them: Groups and People live *inside* Chats now that
 * the bottom bar only carries Chats, Calls and Me. Each card is a compact,
 * tinted tile with a one-line subtitle so the two entry points stay scannable.
 */
@Composable
private fun InboxShortcutCards(
    groupCount: Int,
    onOpenGroups: () -> Unit,
    onOpenPeople: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = GagaDimens.space16, vertical = GagaDimens.space8),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        InboxShortcutCard(
            modifier = Modifier.weight(1f),
            title = "Groups",
            subtitle = if (groupCount == 1) "1 group chat" else "$groupCount group chats",
            icon = Icons.Outlined.Groups,
            tint = GagaTheme.accents.brand,
            onClick = onOpenGroups,
        )
        InboxShortcutCard(
            modifier = Modifier.weight(1f),
            title = "People",
            subtitle = "Find and add friends",
            icon = Icons.Outlined.PersonAdd,
            tint = GagaTheme.accents.ocean,
            onClick = onOpenPeople,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun InboxShortcutCard(
    title: String,
    subtitle: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    tint: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(20.dp),
        color = MaterialTheme.colorScheme.surface,
        tonalElevation = 1.dp,
        shadowElevation = 1.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(42.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(tint.copy(alpha = 0.14f)),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = tint,
                    modifier = Modifier.size(22.dp),
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun HomeRoute(
    onOpenConversation: (conversationId: String) -> Unit,
    onOpenNewChat: () -> Unit,
    onOpenNewGroup: () -> Unit,
    onOpenGroups: () -> Unit,
    onOpenQrScan: () -> Unit,
    onOpenMyQr: () -> Unit,
    onOpenNotifications: () -> Unit = {},
    viewModel: HomeViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val unreadNotifications by viewModel.unreadNotifications.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val scope = rememberCoroutineScope()

    // Conversation awaiting a per-user hide confirmation (opened from the context menu).
    var pendingDelete by remember { mutableStateOf<Conversation?>(null) }
    var currentFilter by rememberSaveable { mutableStateOf(ChatInboxFilter.ALL.name) }
    var createMenuExpanded by remember { mutableStateOf(false) }

    val activeConversations = remember(state.conversations) {
        state.conversations.filterNot { it.isArchived }
    }
    val visibleConversations = remember(state.conversations, currentFilter) {
        filterInboxConversations(
            conversations = state.conversations,
            filter = ChatInboxFilter.entries.firstOrNull { it.name == currentFilter } ?: ChatInboxFilter.ALL,
        )
    }

    LaunchedEffect(state.errorMessage) {
        state.errorMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.consumeError()
        }
    }

    pendingDelete?.let { conversation ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("Hide chat for me?") },
            text = {
                Text(
                    "This hides the conversation from your own chat list on your devices. " +
                        "It does not delete messages for other participants. " +
                        "You can reopen the chat later, or a new message may make it visible again.",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.onDelete(conversation) {
                            scope.launch {
                                if (snackbarHostState.showSnackbar(
                                        message = "Chat hidden for you",
                                        actionLabel = "Undo",
                                    ) == SnackbarResult.ActionPerformed
                                ) viewModel.onRestore(conversation.id)
                            }
                        }
                        pendingDelete = null
                    },
                ) { Text("Hide chat") }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("Cancel") }
            },
        )
    }

    GagaScaffold(
        title = "GaGa",
        brandMark = true,
        compactHeader = true,
        snackbarHostState = snackbarHostState,
        actions = {
            Box {
                IconButton(onClick = { createMenuExpanded = true }) {
                    Icon(Icons.Filled.Add, contentDescription = "Chat actions and create")
                }
                DropdownMenu(
                    expanded = createMenuExpanded,
                    onDismissRequest = { createMenuExpanded = false },
                ) {
                    DropdownMenuItem(
                        text = { Text("New chat") },
                        leadingIcon = { Icon(Icons.Filled.Add, contentDescription = null) },
                        onClick = { createMenuExpanded = false; onOpenNewChat() },
                    )
                    DropdownMenuItem(
                        text = { Text("New group") },
                        leadingIcon = { Icon(Icons.Outlined.Groups, contentDescription = null) },
                        onClick = { createMenuExpanded = false; onOpenNewGroup() },
                    )
                    DropdownMenuItem(
                        text = { Text("My QR code") },
                        leadingIcon = { Icon(Icons.Outlined.QrCode, contentDescription = null) },
                        onClick = { createMenuExpanded = false; onOpenMyQr() },
                    )
                    HorizontalDivider()
                    DropdownMenuItem(
                        text = { Text("Mark all chats read") },
                        leadingIcon = { Icon(Icons.Filled.DoneAll, contentDescription = null) },
                        enabled = state.unreadConversationCount > 0,
                        onClick = { createMenuExpanded = false; viewModel.markAllRead() },
                    )
                    DropdownMenuItem(
                        text = { Text("Archived chats") },
                        leadingIcon = { Icon(Icons.Outlined.Archive, contentDescription = null) },
                        onClick = { createMenuExpanded = false; currentFilter = ChatInboxFilter.ARCHIVED.name },
                    )
                    DropdownMenuItem(
                        text = { Text("Refresh chats") },
                        leadingIcon = { Icon(Icons.Outlined.Refresh, contentDescription = null) },
                        onClick = { createMenuExpanded = false; viewModel.refresh() },
                    )
                }
            }
            IconButton(onClick = onOpenQrScan) {
                Icon(Icons.Outlined.QrCodeScanner, contentDescription = "Scan QR code")
            }
            IconButton(onClick = onOpenNotifications) {
                BadgedBox(
                    badge = {
                        if (unreadNotifications > 0) {
                            Badge { Text(if (unreadNotifications > 99) "99+" else "$unreadNotifications") }
                        }
                    },
                ) {
                    Icon(Icons.Outlined.Notifications, contentDescription = "Notifications")
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = GagaDimens.space16, vertical = GagaDimens.space8),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = androidx.compose.ui.Alignment.CenterVertically,
            ) {
                Text(
                    LocalGagaStrings.current.inboxTitle,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    "${activeConversations.size} conversations",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            GagaSearchBar(
                query = state.query,
                onQueryChange = viewModel::onQueryChange,
                placeholder = "Search chats and recent previews",
            )
            InboxShortcutCards(
                groupCount = activeConversations.count {
                    it.type != app.gagachat.core.model.ConversationType.DIRECT
                },
                onOpenGroups = onOpenGroups,
                onOpenPeople = onOpenNewChat,
            )
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState())
                    .padding(horizontal = GagaDimens.space16, vertical = GagaDimens.space4),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                ChatInboxFilter.entries.forEach { filter ->
                    FilterChip(
                        selected = currentFilter == filter.name,
                        onClick = { currentFilter = filter.name },
                        label = {
                            val count = when (filter) {
                                ChatInboxFilter.ALL -> activeConversations.size
                                ChatInboxFilter.UNREAD -> activeConversations.count { it.unreadCount > 0 }
                                ChatInboxFilter.PINNED -> activeConversations.count { it.isPinned }
                                ChatInboxFilter.GROUPS -> activeConversations.count { it.type != app.gagachat.core.model.ConversationType.DIRECT }
                                ChatInboxFilter.ARCHIVED -> state.conversations.count { it.isArchived }
                            }
                            Text(if (state.isLoading) filter.label else "${filter.label} $count")
                        },
                    )
                }
            }
            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.40f))
            PullToRefreshBox(
                isRefreshing = state.isRefreshing,
                onRefresh = viewModel::refresh,
                modifier = Modifier.fillMaxSize(),
            ) {
            when {
                state.isLoading && state.conversations.isEmpty() -> GagaLoading()
                // Nothing cached and the last sync failed: explain why instead of
                // showing the "no conversations yet" empty state, which would be
                // a lie. Offline gets its own copy and an explicit retry.
                state.conversations.isEmpty() && state.hasSyncError -> {
                    GagaErrorState(
                        title = if (state.isOnline) "Couldn't load chats" else "You're offline",
                        description = if (state.isOnline) {
                            state.errorMessage ?: "Check your connection and try again."
                        } else {
                            "Your chats will appear as soon as you're back online."
                        },
                        onRetry = viewModel::refresh,
                    )
                }
                visibleConversations.isEmpty() -> {
                    Column(Modifier.fillMaxSize()) {
                        GagaEmptyState(
                    icon = Icons.Outlined.ChatBubbleOutline,
                    title = when {
                        state.query.isNotBlank() -> "No matching conversations"
                        currentFilter == ChatInboxFilter.UNREAD.name -> "You're all caught up"
                        currentFilter == ChatInboxFilter.PINNED.name -> "No pinned chats"
                        currentFilter == ChatInboxFilter.GROUPS.name -> "No group conversations"
                        currentFilter == ChatInboxFilter.ARCHIVED.name -> "No archived conversations"
                        else -> "No conversations yet"
                    },
                    brandMark = state.query.isBlank() && currentFilter == ChatInboxFilter.ALL.name,
                    description = when {
                        state.query.isNotBlank() -> "Try another name or message preview."
                        currentFilter == ChatInboxFilter.UNREAD.name -> "Unread conversations will appear here."
                        currentFilter == ChatInboxFilter.PINNED.name -> "Long-press a chat to pin it."
                        currentFilter == ChatInboxFilter.GROUPS.name -> "Your group chats will appear here."
                        currentFilter == ChatInboxFilter.ARCHIVED.name -> "Swipe a chat left or long-press to archive it."
                        else -> "Start a new chat to see it here."
                    },
                    action = {
                        Column {
                            if (state.query.isBlank() && currentFilter == ChatInboxFilter.ALL.name) {
                                TextButton(
                                    onClick = onOpenNewChat,
                                    modifier = Modifier.fillMaxWidth(),
                                ) { Text("Start a new chat") }
                            }
                            TextButton(
                                onClick = viewModel::refresh,
                                modifier = Modifier.fillMaxWidth(),
                            ) { Text("Refresh chats") }
                        }
                    },
                        modifier = Modifier.weight(1f),
                    )
                    }
                }
                else -> {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(
                            top = GagaDimens.space8,
                            bottom = GagaDimens.space24,
                        ),
                    ) {
                        val sections = listOf("Pinned" to visibleConversations.filter { it.isPinned },
                            "Recent" to visibleConversations.filterNot { it.isPinned })
                        sections.forEach { (heading, conversations) ->
                            if (conversations.isNotEmpty()) {
                                if (heading == "Pinned") {
                                    item(key = "section-$heading") {
                                        Text(
                                            text = "PINNED",
                                            modifier = Modifier.padding(
                                                start = GagaDimens.space20,
                                                end = GagaDimens.space20,
                                                top = GagaDimens.space8,
                                                bottom = GagaDimens.space4,
                                            ),
                                            style = MaterialTheme.typography.labelSmall,
                                            fontWeight = FontWeight.SemiBold,
                                            letterSpacing = 0.8.sp,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                }
                                items(items = conversations, key = { it.id }) { conversation ->
                                    ConversationRow(
                                        conversation = conversation,
                                        currentUserId = state.currentUserId,
                                        onClick = { onOpenConversation(conversation.id) },
                                        onTogglePin = { viewModel.onTogglePin(conversation) },
                                        onToggleMute = { viewModel.onToggleMute(conversation) },
                                        onMarkRead = { viewModel.onMarkRead(conversation) },
                                        onToggleArchive = {
                                            viewModel.onToggleArchive(conversation) {
                                                scope.launch {
                                                    snackbarHostState.showSnackbar(
                                                        if (conversation.isArchived) "Chat restored" else "Chat archived",
                                                    )
                                                }
                                            }
                                        },
                                        onRequestDelete = { pendingDelete = conversation },
                                    )
                                }
                            }
                        }
                    }
                }
            }
            }
        }
    }
}
