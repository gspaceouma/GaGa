package app.gagachat.feature.groups

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.Groups
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.gagachat.core.model.CircleType
import app.gagachat.core.ui.component.GagaAvatar
import app.gagachat.core.ui.component.GagaListRow
import app.gagachat.core.ui.component.GagaScaffold
import app.gagachat.core.ui.state.GagaStateHost
import app.gagachat.core.ui.theme.GagaDimens

/** Premium group directory; all counts and rows come from the existing groups state. */
@Composable
fun GroupsScreen(
    onOpenGroup: (String) -> Unit,
    onCreateGroup: () -> Unit,
    onBack: () -> Unit,
    viewModel: GroupsViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    GagaScaffold(
        title = "Groups",
        onBack = onBack,
        floatingActionButton = {
            FloatingActionButton(onClick = onCreateGroup) {
                Icon(Icons.Filled.Add, contentDescription = "Create group")
            }
        },
    ) { padding ->
        GagaStateHost(
            state = state,
            modifier = Modifier.fillMaxSize().padding(padding),
            onRetry = viewModel::refresh,
            emptyIcon = Icons.Outlined.Groups,
            emptyTitle = "No groups yet",
            emptyDescription = "Create a group to chat with several people at once.",
            emptyAction = {
                TextButton(onClick = onCreateGroup) { Text("Create a group") }
            },
        ) { groups ->
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    horizontal = GagaDimens.space16,
                    vertical = GagaDimens.space12,
                ),
                verticalArrangement = Arrangement.spacedBy(GagaDimens.space8),
            ) {
                item(key = "groups-overview") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(22.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerLow,
                    ) {
                        Row(
                            modifier = Modifier.padding(
                                horizontal = GagaDimens.space16,
                                vertical = GagaDimens.space16,
                            ),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(GagaDimens.space4),
                            ) {
                                Text(
                                    "Your communities",
                                    style = MaterialTheme.typography.titleLarge,
                                    fontWeight = FontWeight.SemiBold,
                                )
                                Text(
                                    if (groups.isEmpty()) "Your groups will appear here"
                                    else "${groups.size} group spaces · ${groups.sumOf { it.memberCount }} total memberships",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            TextButton(onClick = onCreateGroup) {
                                Icon(Icons.Filled.Add, contentDescription = null)
                                Text("Create")
                            }
                        }
                    }
                }
                items(groups, key = { it.id }) { group ->
                    val members = "${group.memberCount} member" + if (group.memberCount == 1) "" else "s"
                    val subtitle = if (group.circleType == CircleType.GENERAL) {
                        members
                    } else {
                        "${group.circleType.label} circle  ·  $members"
                    }
                    GagaListRow(
                        title = group.name,
                        subtitle = subtitle,
                        avatar = { GagaAvatar(imageUrl = group.avatar, name = group.name) },
                        onClick = { onOpenGroup(group.id) },
                    )
                }
            }
        }
    }
}
