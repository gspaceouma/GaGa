package app.gagachat.feature.calls.presentation

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.FilterChip
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CallMade
import androidx.compose.material.icons.automirrored.filled.CallMissed
import androidx.compose.material.icons.automirrored.filled.CallReceived
import androidx.compose.material.icons.filled.Call
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.Videocam
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.foundation.layout.Box
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.gagachat.core.model.CallSession
import app.gagachat.core.model.CallStatus
import app.gagachat.core.model.CallType
import app.gagachat.core.ui.component.GagaAvatar
import app.gagachat.core.ui.component.GagaEmptyState
import app.gagachat.core.ui.theme.MessengerTokens
import app.gagachat.core.ui.component.GagaErrorState
import app.gagachat.core.ui.component.GagaLoading
import app.gagachat.core.ui.component.GagaScaffold
import app.gagachat.core.ui.component.GagaSearchBar
import app.gagachat.core.ui.component.GagaSectionHeader
import app.gagachat.core.ui.theme.GagaDimens
import app.gagachat.core.ui.util.TimeFormat
import app.gagachat.feature.calls.call.CallScheduling
import app.gagachat.feature.calls.call.ScheduledCall
import app.gagachat.feature.calls.call.ScheduledCallStore
import java.util.Locale

/**
 * Call history surface (screenshot 173830). Shows a summary subtitle
 * ("N total • M missed"), a name search field, All/Missed tabs, and the list
 * grouped under TODAY / YESTERDAY / date section headers.
 */
@Composable
fun CallHistoryRoute(
    onNavigateBack: (() -> Unit)? = null,
    onOpenConversation: (String) -> Unit,
    onStartCall: (conversationId: String, isVideo: Boolean) -> Unit,
    onNewCall: () -> Unit,
    viewModel: CallViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    var selectedTab by rememberSaveable { mutableIntStateOf(0) }
    var query by rememberSaveable { mutableStateOf("") }
    var confirmClear by remember { mutableStateOf(false) }
    var pendingDetails by remember { mutableStateOf<CallSession?>(null) }
    var historyMenu by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<String?>(null) }
    var showSchedule by remember { mutableStateOf(false) }
    var upcoming by remember { mutableStateOf<List<ScheduledCall>>(emptyList()) }
    val context = LocalContext.current
    val scheduleStore = remember(context) { ScheduledCallStore(context) }
    LaunchedEffect(Unit) { upcoming = scheduleStore.upcoming() }
    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.error) { state.error?.let { snackbar.showSnackbar(it) } }

    val allCalls = state.history
    val missedCount = remember(allCalls) { allCalls.count { it.isMissedCall() } }
    val subtitle = if (allCalls.isEmpty()) {
        null
    } else {
        "${allCalls.size} total \u2022 $missedCount missed"
    }

    val visibleCalls = remember(allCalls, selectedTab, query) {
        allCalls
            .filter { matchesCallFilter(it, CallHistoryFilter.entries.getOrElse(selectedTab) { CallHistoryFilter.ALL }) }
            .filter {
                query.isBlank() ||
                    (it.peerName ?: "").contains(query, ignoreCase = true)
            }
    }

    // History arrives sorted newest-first, so grouping preserves TODAY → YESTERDAY → older.
    val sections = remember(visibleCalls) {
        visibleCalls
            .groupBy { TimeFormat.daySeparator(it.startedAt).uppercase(Locale.getDefault()) }
            .toList()
    }

    GagaScaffold(
        title = "Calls",
        subtitle = subtitle,
        snackbarHostState = snackbar,
        // Calls is a primary bottom tab; avoid a misleading Back button.
        onBack = onNavigateBack,
        actions = {
            IconButton(onClick = onNewCall) { Icon(Icons.Filled.Add, "New call") }
            Box {
                IconButton(onClick = { historyMenu = true }) { Icon(Icons.Filled.MoreVert, "Call history options") }
                DropdownMenu(expanded = historyMenu, onDismissRequest = { historyMenu = false }) {
                    DropdownMenuItem(text = { Text("Schedule a call") }, onClick = { historyMenu = false; showSchedule = true })
                    DropdownMenuItem(text = { Text("Refresh") }, onClick = { historyMenu = false; viewModel.refreshHistory() })
                    if (allCalls.isNotEmpty()) DropdownMenuItem(text = { Text("Clear history") }, onClick = { historyMenu = false; confirmClear = true })
                }
            }
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            Surface(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = GagaDimens.space16, vertical = GagaDimens.space8),
                shape = RoundedCornerShape(MessengerTokens.cardRadiusDp.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
                Row(
                    modifier = Modifier.padding(
                        horizontal = GagaDimens.space16,
                        vertical = GagaDimens.space12,
                    ),
                    horizontalArrangement = Arrangement.spacedBy(GagaDimens.space8),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Total calls", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(allCalls.size.toString(), style = MaterialTheme.typography.titleLarge,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Missed", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(missedCount.toString(), style = MaterialTheme.typography.titleLarge,
                            color = if (missedCount > 0) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                    }
                    Column(Modifier.weight(1f)) {
                        Text("Scheduled", style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Text(upcoming.size.toString(), style = MaterialTheme.typography.titleLarge,
                            fontWeight = androidx.compose.ui.text.font.FontWeight.SemiBold)
                    }
                }
            }
            GagaSearchBar(
                query = query,
                onQueryChange = { query = it },
                placeholder = "Search by name...",
            )
            LazyRow(
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 12.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(CallHistoryFilter.entries) { filter ->
                    val count = allCalls.count { matchesCallFilter(it, filter) }
                    FilterChip(selected = selectedTab == filter.ordinal,
                        onClick = { selectedTab = filter.ordinal },
                        label = { Text("${filter.label} ($count)") })
                }
            }
            when {
                state.isLoading && allCalls.isEmpty() -> {
                    GagaLoading(modifier = Modifier.padding(top = GagaDimens.space24))
                }
                state.error != null && allCalls.isEmpty() -> {
                    GagaErrorState(
                        title = "Couldn't load calls",
                        description = state.error,
                        onRetry = viewModel::refreshHistory,
                    )
                }
                visibleCalls.isEmpty() -> {
                    GagaEmptyState(
                        icon = Icons.Filled.Call,
                        title = when {
                            query.isNotBlank() -> "No matching calls"
                            selectedTab > 0 -> "No ${CallHistoryFilter.entries[selectedTab].label.lowercase()} calls"
                            else -> "No calls yet"
                        },
                        description = when {
                            query.isNotBlank() -> "Try a different name."
                            selectedTab > 0 -> "Try another filter to see your other calls."
                            else -> "Your voice and video call history will appear here."
                        },
                    )
                }
                else -> {
                    LazyColumn(modifier = Modifier.fillMaxSize()) {
                        if (upcoming.isNotEmpty() && selectedTab == 0 && query.isBlank()) {
                            item(key = "upcoming_header") {
                                GagaSectionHeader(text = "UPCOMING")
                            }
                            items(upcoming, key = { "sched_" + it.id }) { scheduled ->
                                UpcomingCallRow(
                                    call = scheduled,
                                    onAddToCalendar = {
                                        runCatching {
                                            context.startActivity(CallScheduling.calendarIntent(scheduled))
                                        }
                                    },
                                    onShare = {
                                        val share = CallScheduling.shareIntent(scheduled)
                                        runCatching {
                                            context.startActivity(
                                                android.content.Intent.createChooser(share, "Share call link"),
                                            )
                                        }
                                    },
                                    onRemove = {
                                        upcoming = scheduleStore.remove(scheduled.id)
                                    },
                                )
                            }
                        }
                        sections.forEach { (label, calls) ->
                            item(key = "header_$label") {
                                GagaSectionHeader(text = label)
                            }
                            items(calls, key = { it.id }) { call ->
                                CallHistoryRow(
                                    call = call,
                                    onClick = { onOpenConversation(call.conversationId) },
                                    onCall = { onStartCall(call.conversationId, false) },
                                    onVideoCall = { onStartCall(call.conversationId, true) },
                                    onDelete = { pendingDelete = call.id },
                                    onDetails = { pendingDetails = call },
                                )
                            }
                        }
                    }
                }
            }
        }
    }
    pendingDetails?.let { call ->
        AlertDialog(onDismissRequest = { pendingDetails = null },
            title = { Text(call.peerName?.takeIf { it.isNotBlank() } ?: "Call details") },
            text = { Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(callSubtitle(call))
                Text("Started: " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(call.startedAt)))
                call.endedAt?.let { Text("Ended: " + java.text.DateFormat.getDateTimeInstance().format(java.util.Date(it))) }
                Text("Status: " + call.status.name.lowercase().replace('_', ' '))
            } },
            confirmButton = { TextButton(onClick = { pendingDetails = null; onOpenConversation(call.conversationId) }) { Text("Message") } },
            dismissButton = { TextButton(onClick = { pendingDetails = null }) { Text("Close") } })
    }
    pendingDelete?.let { id ->
        AlertDialog(onDismissRequest = { pendingDelete = null }, title = { Text("Remove call record?") },
            text = { Text("Hide this record on this phone, including after refresh. Other devices and participants keep their records.") },
            confirmButton = { TextButton(onClick = { viewModel.deleteCall(id); pendingDelete = null }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { pendingDelete = null }) { Text("Cancel") } })
    }

    if (showSchedule) {
        val candidates = remember(allCalls) {
            allCalls
                .mapNotNull { call ->
                    val name = call.peerName?.takeIf { it.isNotBlank() } ?: return@mapNotNull null
                    ScheduleCandidate(call.conversationId, name)
                }
                .distinctBy { it.conversationId }
        }
        ScheduleCallDialog(
            candidates = candidates,
            onDismiss = { showSchedule = false },
            onScheduled = { scheduled ->
                upcoming = scheduleStore.upcoming()
                showSchedule = false
                val share = CallScheduling.shareIntent(scheduled)
                runCatching {
                    context.startActivity(
                        android.content.Intent.createChooser(share, "Share call link"),
                    )
                }
            },
        )
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear call history?") },
            text = { Text("Hide the currently loaded call history on this phone. Other devices and participants keep their records.") },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.clearHistory()
                        confirmClear = false
                    },
                ) { Text("Clear") }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) { Text("Cancel") }
            },
        )
    }
}

@Composable
internal fun CallHistoryRow(
    call: CallSession,
    onClick: () -> Unit,
    onCall: () -> Unit,
    onVideoCall: () -> Unit,
    onDelete: () -> Unit,
    onDetails: () -> Unit,
) {
    var menu by remember { mutableStateOf(false) }
    val missed = call.isMissedCall()
    val directionIcon = when {
        missed -> Icons.AutoMirrored.Filled.CallMissed
        call.isOutgoing -> Icons.AutoMirrored.Filled.CallMade
        else -> Icons.AutoMirrored.Filled.CallReceived
    }
    val directionColor = when (call.status) {
        CallStatus.MISSED, CallStatus.FAILED -> MaterialTheme.colorScheme.error
        CallStatus.REJECTED, CallStatus.BUSY -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.primary
    }

    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = GagaDimens.space12, vertical = 3.dp)
            .shadow(
                elevation = if (missed) 2.dp else 1.dp,
                shape = RoundedCornerShape(MessengerTokens.cardRadiusDp.dp),
            )
            .clip(RoundedCornerShape(MessengerTokens.cardRadiusDp.dp))
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(MessengerTokens.cardRadiusDp.dp),
        color = if (missed) {
            MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.45f)
        } else {
            MaterialTheme.colorScheme.surface
        },
        tonalElevation = 0.dp,
    ) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 68.dp)
            .padding(start = GagaDimens.space12, end = GagaDimens.space4, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        GagaAvatar(
            imageUrl = call.peerAvatar,
            name = call.peerName?.takeIf { it.isNotBlank() } ?: "GaGa User",
            size = 40.dp,
        )
        Spacer(Modifier.width(GagaDimens.space12))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = call.peerName?.takeIf { it.isNotBlank() } ?: "GaGa User",
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(GagaDimens.space2))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = directionIcon,
                    contentDescription = null,
                    tint = directionColor,
                    modifier = Modifier.size(GagaDimens.iconSmall),
                )
                Spacer(Modifier.width(GagaDimens.space4))
                Text(
                    text = callSubtitle(call),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        IconButton(onClick = if (call.type == CallType.VIDEO) onVideoCall else onCall) {
            Icon(
                imageVector = if (call.type == CallType.VIDEO) Icons.Filled.Videocam else Icons.Filled.Call,
                contentDescription = if (call.type == CallType.VIDEO) "Video call" else "Voice call",
                tint = MaterialTheme.colorScheme.primary,
            )
        }
        Box {
            IconButton(onClick = { menu = true }) { Icon(Icons.Filled.MoreVert, "Call options") }
            DropdownMenu(menu, { menu = false }) {
                DropdownMenuItem(text = { Text("Voice call") }, onClick = { menu = false; onCall() })
                DropdownMenuItem(text = { Text("Message") }, onClick = { menu = false; onClick() })
                DropdownMenuItem(text = { Text("Call details") }, onClick = { menu = false; onDetails() })
                DropdownMenuItem(text = { Text("Video call") }, onClick = { menu = false; onVideoCall() })
                DropdownMenuItem(text = { Text("Remove record") }, onClick = { menu = false; onDelete() })
            }
        }
    }
    }
}

private fun CallSession.isMissedCall(): Boolean =
    !isOutgoing && status == CallStatus.MISSED

/** e.g. "Missed • Voice • 5h ago" or "Outgoing • Video • 1:27". */
private fun callSubtitle(call: CallSession): String {
    val direction = when {
        call.isMissedCall() -> "Missed"
        call.status == CallStatus.MISSED -> "No answer"
        call.status == CallStatus.REJECTED -> "Declined"
        call.status == CallStatus.BUSY -> "Busy"
        call.status == CallStatus.FAILED -> "Failed"
        call.isOutgoing -> "Outgoing"
        else -> "Incoming"
    }
    val kind = if (call.type == CallType.VIDEO) "Video" else "Voice"
    val tail = call.durationMs
        ?.takeIf { it > 0L }
        ?.let { TimeFormat.callDuration(it) }
        ?: TimeFormat.callRelativeTime(call.startedAt)
    return "$direction \u2022 $kind \u2022 $tail"
}

internal enum class CallHistoryFilter(val label: String) {
    ALL("All"), MISSED("Missed"), INCOMING("Incoming"), OUTGOING("Outgoing"), VOICE("Voice"), VIDEO("Video")
}

internal fun matchesCallFilter(call: CallSession, filter: CallHistoryFilter): Boolean = when (filter) {
    CallHistoryFilter.ALL -> true
    CallHistoryFilter.MISSED -> call.isMissedCall()
    CallHistoryFilter.INCOMING -> !call.isOutgoing
    CallHistoryFilter.OUTGOING -> call.isOutgoing
    CallHistoryFilter.VOICE -> call.type == CallType.AUDIO
    CallHistoryFilter.VIDEO -> call.type == CallType.VIDEO
}
