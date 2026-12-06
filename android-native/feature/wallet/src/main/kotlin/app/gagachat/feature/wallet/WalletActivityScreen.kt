package app.gagachat.feature.wallet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.gagachat.core.model.CoinActivity
import app.gagachat.core.model.CoinActivityType
import app.gagachat.core.ui.component.GagaScaffold
import app.gagachat.core.ui.state.GagaStateHost
import app.gagachat.core.ui.theme.GagaDimens

/**
 * Full-screen wallet activity, ported from the wallet redesign's Activity
 * screen but backed by the real, server-authoritative coin ledger. Nothing here
 * is invented: every row is a row of `wallet_transactions`.
 */
@Composable
fun WalletActivityScreen(
    onBack: () -> Unit,
    viewModel: WalletViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val hasMore by viewModel.hasMoreActivity.collectAsStateWithLifecycle()
    val loadingMore by viewModel.loadingMore.collectAsStateWithLifecycle()

    var filter by rememberSaveable { mutableStateOf("All") }
    var query by rememberSaveable { mutableStateOf("") }
    var receipt by remember { mutableStateOf<CoinActivity?>(null) }
    val clipboard = LocalClipboardManager.current

    LaunchedEffect(Unit) { viewModel.refresh() }

    GagaScaffold(
        title = "Activity",
        subtitle = "Every coin movement, newest first",
        onBack = onBack,
    ) { padding ->
        GagaStateHost(
            state = state,
            modifier = Modifier.fillMaxSize().padding(padding),
            onRetry = viewModel::refresh,
            emptyIcon = Icons.Outlined.History,
            emptyTitle = "No wallet activity",
            emptyDescription = "Completed coin transactions will appear here.",
        ) { ui ->
            val visible = ui.activity
                .filter { entry ->
                    when (filter) {
                        "Sent" -> entry.type in listOf(CoinActivityType.SENT, CoinActivityType.SPEND)
                        "Received" -> entry.type in listOf(
                            CoinActivityType.RECEIVED,
                            CoinActivityType.TOPUP,
                            CoinActivityType.REWARD,
                            CoinActivityType.REFUND,
                        )
                        else -> true
                    }
                }
                .filter { entry ->
                    query.isBlank() || entry.searchText().contains(query.trim(), ignoreCase = true)
                }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = GagaDimens.space16,
                    end = GagaDimens.space16,
                    top = GagaDimens.space12,
                    bottom = GagaDimens.space32,
                ),
                verticalArrangement = Arrangement.spacedBy(GagaDimens.space8),
            ) {
                item(key = "search") {
                    OutlinedTextField(
                        value = query,
                        onValueChange = { query = it },
                        modifier = Modifier.fillMaxWidth(),
                        singleLine = true,
                        leadingIcon = { Icon(Icons.Outlined.Search, null) },
                        placeholder = { Text("Search activity") },
                        shape = MaterialTheme.shapes.small,
                    )
                }
                item(key = "filters") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("All", "Sent", "Received").forEach { label ->
                            FilterChip(
                                selected = filter == label,
                                onClick = { filter = label },
                                label = { Text(label) },
                            )
                        }
                    }
                }

                if (visible.isEmpty()) {
                    item(key = "empty") {
                        Column(
                            Modifier.fillMaxWidth().padding(GagaDimens.space24),
                            horizontalAlignment = Alignment.CenterHorizontally,
                        ) {
                            Icon(
                                Icons.Outlined.History,
                                null,
                                Modifier.size(32.dp),
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                if (query.isNotBlank()) "No matching activity"
                                else "No ${if (filter == "All") "coin" else filter.lowercase()} activity",
                                Modifier.padding(top = 8.dp),
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                } else {
                    val grouped = visible.groupBy { dayLabel(it.createdAt) }
                    grouped.forEach { (label, entries) ->
                        item(key = "header-$label") {
                            Text(
                                label,
                                style = MaterialTheme.typography.labelLarge,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.padding(top = GagaDimens.space8),
                            )
                        }
                        items(entries, key = { it.id }) { entry ->
                            TransactionRow(entry) { receipt = entry }
                        }
                    }

                    if (hasMore && filter == "All" && query.isBlank()) {
                        item(key = "load-more") {
                            Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                                if (loadingMore) {
                                    CircularProgressIndicator(Modifier.size(28.dp))
                                } else {
                                    OutlinedButton(onClick = viewModel::loadMoreActivity) {
                                        Text("Load older activity")
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    receipt?.let { entry ->
        ReceiptDialog(
            entry = entry,
            onDismiss = { receipt = null },
            onCopy = { clipboard.setText(AnnotatedString(entry.id)) },
        )
    }
}

private fun CoinActivity.searchText(): String = buildString {
    append(amount)
    append(' ')
    append(id)
    if (!note.isNullOrBlank()) { append(' '); append(note) }
    if (!counterpartyName.isNullOrBlank()) { append(' '); append(counterpartyName) }
    if (!counterpartyId.isNullOrBlank()) { append(' '); append(counterpartyId) }
}
