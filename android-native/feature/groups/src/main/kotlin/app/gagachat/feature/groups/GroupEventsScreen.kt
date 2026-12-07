package app.gagachat.feature.groups

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.gagachat.core.model.EventRsvp
import app.gagachat.core.model.GroupEvent
import app.gagachat.core.ui.component.GagaEmptyState
import app.gagachat.core.ui.component.GagaPrimaryButton
import app.gagachat.core.ui.component.GagaScaffold
import app.gagachat.core.ui.component.GagaSecondaryButton
import app.gagachat.core.ui.theme.GagaDimens
import java.text.DateFormat
import java.util.Calendar
import java.util.Date

/** Group calendar (CircleTool.EVENTS). */
@Composable
fun GroupEventsScreen(
    onBack: () -> Unit,
    viewModel: GroupEventsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    var showCreate by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(state.errorMessage) {
        state.errorMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessages()
        }
    }
    LaunchedEffect(state.noticeMessage) {
        state.noticeMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessages()
        }
    }

    GagaScaffold(
        title = "Events",
        onBack = onBack,
        snackbarHostState = snackbarHostState,
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = { showCreate = true },
                icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                text = { Text("New event") },
            )
        },
    ) { padding ->
        when {
            state.isLoading -> Box(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }

            state.events.isEmpty() -> GagaEmptyState(
                icon = Icons.Outlined.CalendarMonth,
                title = "No events yet",
                description = "Plan a meetup, a class or a shift. Everyone in the group can RSVP.",
                modifier = Modifier.fillMaxSize().padding(padding),
                action = {
                    GagaPrimaryButton(
                        text = "Create the first event",
                        onClick = { showCreate = true },
                        modifier = Modifier.padding(horizontal = GagaDimens.space32),
                    )
                },
            )

            else -> LazyColumn(
                modifier = Modifier.fillMaxSize().padding(padding),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(
                    start = GagaDimens.space16,
                    end = GagaDimens.space16,
                    top = GagaDimens.space8,
                    bottom = 96.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(GagaDimens.space12),
            ) {
                items(state.events, key = { it.id }) { event ->
                    EventCard(
                        event = event,
                        currentUserId = viewModel.currentUserId,
                        enabled = !state.isSaving,
                        onRsvp = { viewModel.rsvp(event.id, it) },
                        onDelete = { viewModel.deleteEvent(event.id) },
                    )
                }
            }
        }
    }

    if (showCreate) {
        EventEditorDialog(
            isSaving = state.isSaving,
            onDismiss = { showCreate = false },
            onCreate = { title, startsAt, endsAt, description, location ->
                viewModel.createEvent(title, startsAt, endsAt, description, location) {
                    showCreate = false
                }
            },
        )
    }
}

@Composable
private fun EventCard(
    event: GroupEvent,
    currentUserId: String,
    enabled: Boolean,
    onRsvp: (EventRsvp) -> Unit,
    onDelete: () -> Unit,
) {
    val mine = event.rsvpFor(currentUserId)
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = GagaDimens.space4),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = event.title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = event.timeLabel { formatDateTime(it) },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
            if (event.createdBy == currentUserId) {
                IconButton(enabled = enabled, onClick = onDelete) {
                    Icon(
                        Icons.Filled.Delete,
                        contentDescription = "Delete ${event.title}",
                        tint = MaterialTheme.colorScheme.error,
                    )
                }
            }
        }
        event.location?.takeIf { it.isNotBlank() }?.let { location ->
            Spacer(Modifier.height(GagaDimens.space2))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Outlined.LocationOn,
                    contentDescription = null,
                    modifier = Modifier.height(16.dp),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Text(
                    text = location,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        event.description?.takeIf { it.isNotBlank() }?.let { description ->
            Spacer(Modifier.height(GagaDimens.space4))
            Text(
                text = description,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.height(GagaDimens.space8))
        Row(horizontalArrangement = Arrangement.spacedBy(GagaDimens.space8)) {
            EventRsvp.entries.forEach { option ->
                FilterChip(
                    selected = mine == option,
                    enabled = enabled,
                    onClick = { onRsvp(option) },
                    label = { Text(option.label) },
                )
            }
        }
        val going = event.count(EventRsvp.GOING)
        val maybe = event.count(EventRsvp.MAYBE)
        if (going + maybe > 0) {
            Text(
                text = buildString {
                    append("$going going")
                    if (maybe > 0) append(" · $maybe maybe")
                },
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun EventEditorDialog(
    isSaving: Boolean,
    onDismiss: () -> Unit,
    onCreate: (String, Long, Long?, String?, String?) -> Unit,
) {
    val context = LocalContext.current
    var title by rememberSaveable { mutableStateOf("") }
    var location by rememberSaveable { mutableStateOf("") }
    var description by rememberSaveable { mutableStateOf("") }
    var startsAt by rememberSaveable { mutableLongStateOf(defaultStart()) }
    var endsAt by rememberSaveable { mutableLongStateOf(0L) }

    AlertDialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        title = { Text("New event") },
        text = {
            Column {
                OutlinedTextField(
                    value = title,
                    onValueChange = { title = it.take(120) },
                    label = { Text("Title") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(GagaDimens.space8))
                OutlinedTextField(
                    value = location,
                    onValueChange = { location = it.take(200) },
                    label = { Text("Location (optional)") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(GagaDimens.space8))
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it.take(2000) },
                    label = { Text("Details (optional)") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth(),
                )
                Spacer(Modifier.height(GagaDimens.space12))
                TextButton(onClick = {
                    pickDateTime(context, startsAt) { startsAt = it }
                }) { Text("Starts: ${formatDateTime(startsAt)}") }
                TextButton(onClick = {
                    pickDateTime(context, if (endsAt > 0L) endsAt else startsAt + 60 * 60 * 1000L) {
                        endsAt = it
                    }
                }) {
                    Text(if (endsAt > 0L) "Ends: ${formatDateTime(endsAt)}" else "Add an end time")
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = !isSaving && title.isNotBlank(),
                onClick = {
                    onCreate(
                        title,
                        startsAt,
                        endsAt.takeIf { it > 0L },
                        description.takeIf { it.isNotBlank() },
                        location.takeIf { it.isNotBlank() },
                    )
                },
            ) { Text(if (isSaving) "Saving…" else "Create") }
        },
        dismissButton = {
            TextButton(enabled = !isSaving, onClick = onDismiss) { Text("Cancel") }
        },
    )
}

private fun defaultStart(): Long = Calendar.getInstance().apply {
    add(Calendar.HOUR_OF_DAY, 1)
    set(Calendar.MINUTE, 0)
    set(Calendar.SECOND, 0)
    set(Calendar.MILLISECOND, 0)
}.timeInMillis

private fun formatDateTime(millis: Long): String =
    DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT).format(Date(millis))

/** Date picker followed by a time picker, returning epoch millis. */
private fun pickDateTime(context: Context, initialMillis: Long, onPicked: (Long) -> Unit) {
    val calendar = Calendar.getInstance().apply { timeInMillis = initialMillis }
    DatePickerDialog(
        context,
        { _, year, month, day ->
            val chosen = Calendar.getInstance().apply {
                timeInMillis = initialMillis
                set(Calendar.YEAR, year)
                set(Calendar.MONTH, month)
                set(Calendar.DAY_OF_MONTH, day)
            }
            TimePickerDialog(
                context,
                { _, hour, minute ->
                    chosen.set(Calendar.HOUR_OF_DAY, hour)
                    chosen.set(Calendar.MINUTE, minute)
                    chosen.set(Calendar.SECOND, 0)
                    chosen.set(Calendar.MILLISECOND, 0)
                    onPicked(chosen.timeInMillis)
                },
                calendar.get(Calendar.HOUR_OF_DAY),
                calendar.get(Calendar.MINUTE),
                true,
            ).show()
        },
        calendar.get(Calendar.YEAR),
        calendar.get(Calendar.MONTH),
        calendar.get(Calendar.DAY_OF_MONTH),
    ).show()
}
