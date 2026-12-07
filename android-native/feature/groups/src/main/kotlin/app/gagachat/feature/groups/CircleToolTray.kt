package app.gagachat.feature.groups

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.Assignment
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.Poll
import androidx.compose.material.icons.outlined.ReceiptLong
import androidx.compose.material.icons.outlined.Shield
import androidx.compose.material.icons.outlined.StickyNote2
import androidx.compose.material.icons.outlined.Translate
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import app.gagachat.core.model.CircleTool
import app.gagachat.core.model.CircleType
import app.gagachat.core.ui.component.GagaSectionHeader
import app.gagachat.core.ui.theme.GagaDimens

/**
 * Whether a circle tool has a real destination in this build.
 *
 * The tray exists to stop the app from pretending. A tool is either wired to a
 * screen ([READY]) or it is honestly labelled "Soon" — there is no third state
 * where tapping it does nothing.
 */
enum class CircleToolAvailability { READY, SOON }

data class CircleToolEntry(
    val tool: CircleTool,
    val availability: CircleToolAvailability,
)

/**
 * Single source of truth for the tool tray. Kept free of Compose so it can be
 * unit-tested without an Android runtime.
 */
object CircleToolCatalog {

    /** Tools with a shipped destination. Add to this set when a screen lands. */
    private val ready: Set<CircleTool> = setOf(CircleTool.EVENTS)

    fun entries(circleType: CircleType): List<CircleToolEntry> =
        circleType.tools.map { tool ->
            CircleToolEntry(
                tool = tool,
                availability = if (tool in ready) CircleToolAvailability.READY else CircleToolAvailability.SOON,
            )
        }

    fun isReady(tool: CircleTool): Boolean = tool in ready

    /** Label used when a not-yet-shipped tool is tapped. */
    fun soonMessage(tool: CircleTool): String =
        "${tool.label} is coming soon in this build."
}

/** Icon per tool. UI-only, so it lives outside the testable catalog. */
private fun CircleTool.icon(): ImageVector = when (this) {
    CircleTool.TASKS -> Icons.Outlined.CheckCircle
    CircleTool.ASSIGNMENTS -> Icons.Outlined.Assignment
    CircleTool.EVENTS -> Icons.Outlined.CalendarMonth
    CircleTool.REMINDERS -> Icons.Outlined.Alarm
    CircleTool.POLLS -> Icons.Outlined.Poll
    CircleTool.SHARED_LIST -> Icons.Outlined.Checklist
    CircleTool.SPLIT_BILL -> Icons.Outlined.ReceiptLong
    CircleTool.LIVE_LOCATION -> Icons.Outlined.LocationOn
    CircleTool.SAFE_CHECK_IN -> Icons.Outlined.Shield
    CircleTool.NOTES -> Icons.Outlined.StickyNote2
    CircleTool.TRANSLATE -> Icons.Outlined.Translate
}

/**
 * The structured tools for a circle, rendered as a chip tray above the member
 * list. Ordering comes from [CircleType.tools], so a Family circle surfaces
 * check-ins and a Class circle surfaces assignments without any per-screen
 * branching.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CircleToolTray(
    circleType: CircleType,
    onToolClick: (CircleTool) -> Unit,
    modifier: Modifier = Modifier,
) {
    val entries = CircleToolCatalog.entries(circleType)
    if (entries.isEmpty()) return

    Column(modifier = modifier.fillMaxWidth()) {
        GagaSectionHeader("${circleType.label} circle tools")
        FlowRow(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = GagaDimens.space16),
            horizontalArrangement = Arrangement.spacedBy(GagaDimens.space8),
            verticalArrangement = Arrangement.spacedBy(GagaDimens.space4),
        ) {
            entries.forEach { entry ->
                AssistChip(
                    onClick = { onToolClick(entry.tool) },
                    label = { Text(entry.tool.label) },
                    leadingIcon = {
                        Icon(
                            imageVector = entry.tool.icon(),
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                    },
                    trailingIcon = if (entry.availability == CircleToolAvailability.SOON) {
                        {
                            Text(
                                text = "Soon",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        null
                    },
                )
            }
        }
    }
}
