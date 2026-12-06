package app.gagachat.feature.calls.presentation

import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.gagachat.core.ui.theme.GagaDimens
import app.gagachat.feature.calls.call.CallScheduling
import app.gagachat.feature.calls.call.ScheduledCall
import app.gagachat.feature.calls.call.ScheduledCallStore
import java.text.DateFormat
import java.util.Calendar
import java.util.UUID

/** A person the user can schedule a call with. */
data class ScheduleCandidate(val conversationId: String, val name: String)

/**
 * "Schedule a call" dialog.
 *
 * The flow is intentionally short: pick a person from recent conversations,
 * pick a date and time with the platform pickers, choose a duration, then save.
 * Saving stores the plan locally and offers the two delivery paths that work
 * without a server: add it to the device calendar, or share the meeting link.
 */
@Composable
fun ScheduleCallDialog(
    candidates: List<ScheduleCandidate>,
    onDismiss: () -> Unit,
    onScheduled: (ScheduledCall) -> Unit,
) {
    val context = LocalContext.current
    val store = remember(context) { ScheduledCallStore(context) }
    var selected by remember { mutableStateOf(candidates.firstOrNull()) }
    var isVideo by remember { mutableStateOf(true) }
    var duration by remember { mutableStateOf(30) }
    var startAt by remember {
        mutableLongStateOf(
            Calendar.getInstance().apply {
                add(Calendar.HOUR_OF_DAY, 1)
                set(Calendar.SECOND, 0)
                set(Calendar.MILLISECOND, 0)
            }.timeInMillis,
        )
    }
    val canSave = selected != null

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Schedule a call") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(GagaDimens.space12)) {
                Text(
                    text = if (candidates.isEmpty()) {
                        "Call someone first, then you can schedule a follow-up."
                    } else {
                        "Who is it with?"
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (candidates.isNotEmpty()) {
                    LazyColumn(modifier = Modifier.heightIn(max = 148.dp)) {
                        items(candidates, key = { it.conversationId }) { candidate ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable { selected = candidate }
                                    .padding(vertical = GagaDimens.space8),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(GagaDimens.space8),
                            ) {
                                FilterChip(
                                    selected = selected?.conversationId == candidate.conversationId,
                                    onClick = { selected = candidate },
                                    label = {
                                        Text(
                                            text = candidate.name,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    },
                                )
                            }
                        }
                    }
                    HorizontalDivider()
                }

                Row(horizontalArrangement = Arrangement.spacedBy(GagaDimens.space8)) {
                    FilterChip(
                        selected = isVideo,
                        onClick = { isVideo = true },
                        label = { Text("Video") },
                    )
                    FilterChip(
                        selected = !isVideo,
                        onClick = { isVideo = false },
                        label = { Text("Voice") },
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(GagaDimens.space8),
                ) {
                    ScheduleField(
                        icon = Icons.Filled.CalendarMonth,
                        text = DateFormat.getDateInstance(DateFormat.MEDIUM)
                            .format(java.util.Date(startAt)),
                        onClick = { showDatePicker(context, startAt) { startAt = it } },
                        modifier = Modifier.weight(1f),
                    )
                    ScheduleField(
                        icon = Icons.Filled.Schedule,
                        text = DateFormat.getTimeInstance(DateFormat.SHORT)
                            .format(java.util.Date(startAt)),
                        onClick = { showTimePicker(context, startAt) { startAt = it } },
                        modifier = Modifier.weight(1f),
                    )
                }

                Row(horizontalArrangement = Arrangement.spacedBy(GagaDimens.space8)) {
                    listOf(15, 30, 60).forEach { minutes ->
                        FilterChip(
                            selected = duration == minutes,
                            onClick = { duration = minutes },
                            label = { Text("${minutes}m") },
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = canSave,
                onClick = {
                    val person = selected ?: return@TextButton
                    val call = ScheduledCall(
                        id = UUID.randomUUID().toString(),
                        conversationId = person.conversationId,
                        peerName = person.name,
                        isVideo = isVideo,
                        startAtMillis = startAt,
                        durationMinutes = duration,
                    )
                    store.add(call)
                    onScheduled(call)
                },
            ) { Text("Save") }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        },
    )
}

@Composable
private fun ScheduleField(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .clickable(onClick = onClick)
            .padding(vertical = GagaDimens.space8),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(GagaDimens.space4),
    ) {
        Icon(icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text(text = text, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

private fun showDatePicker(context: Context, initial: Long, onPicked: (Long) -> Unit) {
    val cal = Calendar.getInstance().apply { timeInMillis = initial }
    DatePickerDialog(
        context,
        { _, year, month, day ->
            cal.set(Calendar.YEAR, year)
            cal.set(Calendar.MONTH, month)
            cal.set(Calendar.DAY_OF_MONTH, day)
            onPicked(cal.timeInMillis)
        },
        cal.get(Calendar.YEAR),
        cal.get(Calendar.MONTH),
        cal.get(Calendar.DAY_OF_MONTH),
    ).show()
}

private fun showTimePicker(context: Context, initial: Long, onPicked: (Long) -> Unit) {
    val cal = Calendar.getInstance().apply { timeInMillis = initial }
    TimePickerDialog(
        context,
        { _, hour, minute ->
            cal.set(Calendar.HOUR_OF_DAY, hour)
            cal.set(Calendar.MINUTE, minute)
            cal.set(Calendar.SECOND, 0)
            onPicked(cal.timeInMillis)
        },
        cal.get(Calendar.HOUR_OF_DAY),
        cal.get(Calendar.MINUTE),
        false,
    ).show()
}

/** One-line summary used in the "Upcoming" section of the call history. */
@Composable
fun UpcomingCallRow(
    call: ScheduledCall,
    onAddToCalendar: () -> Unit,
    onShare: () -> Unit,
    onRemove: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = GagaDimens.space16, vertical = GagaDimens.space8),
        verticalArrangement = Arrangement.spacedBy(GagaDimens.space4),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = CallScheduling.title(call),
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT)
                        .format(java.util.Date(call.startAtMillis)),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(GagaDimens.space8)) {
            TextButton(onClick = onAddToCalendar) { Text("Add to calendar") }
            TextButton(onClick = onShare) { Text("Share link") }
            TextButton(onClick = onRemove) { Text("Remove") }
        }
    }
}
