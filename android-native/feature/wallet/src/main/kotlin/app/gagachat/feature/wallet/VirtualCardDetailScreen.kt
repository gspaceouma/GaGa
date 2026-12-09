package app.gagachat.feature.wallet

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.gagachat.core.model.VirtualCard
import app.gagachat.core.ui.component.GagaScaffold
import app.gagachat.core.ui.component.MessengerSectionCard
import app.gagachat.core.ui.state.GagaStateHost
import app.gagachat.core.ui.state.ScreenState
import app.gagachat.core.ui.theme.GagaDimens
import java.time.Instant
import java.time.ZoneId

/**
 * Read-only detail for one virtual card.
 *
 * This screen exists to prove a negative: there is no field here that can show,
 * copy or reveal a full card number or a CVV, because the app never receives
 * them. Everything below comes from the `virtual_cards_for_me` projection
 * (`brand`, `last4`, `exp_month`, `exp_year`, `status`, `currency`,
 * `daily_limit`, `created_at`) and nothing else.
 *
 * If the card id is unknown — because it was cancelled, or because the user
 * opened a stale deep link — the screen says so instead of inventing a card.
 */
@Composable
fun VirtualCardDetailScreen(
    cardId: String,
    onBack: () -> Unit,
    viewModel: VirtualCardViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()

    LaunchedEffect(cardId) { viewModel.refresh() }

    // Resolve the id against the loaded snapshot. "Loaded but this id is not
    // mine" is an empty state, not an error: the card was cancelled, or the
    // link is stale. Every other state passes through untouched.
    val derived: ScreenState<VirtualCard> = when (val current = state) {
        is ScreenState.Content -> current.data.cards.firstOrNull { it.id == cardId }
            ?.let { ScreenState.Content(it) }
            ?: ScreenState.Empty
        ScreenState.Initial -> ScreenState.Initial
        ScreenState.Loading -> ScreenState.Empty
        ScreenState.Empty -> ScreenState.Empty
        ScreenState.Offline -> ScreenState.Offline
        is ScreenState.Error -> current
        is ScreenState.PermissionDenied -> current
        ScreenState.SessionExpired -> ScreenState.SessionExpired
    }

    GagaScaffold(
        title = "Card details",
        subtitle = "Display details only \u2014 no card number is stored",
        onBack = onBack,
        actions = {
            if (refreshing) {
                CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
            } else {
                TextButton(onClick = viewModel::refresh) { Text("Refresh") }
            }
        },
    ) { padding ->
        GagaStateHost(
            state = derived,
            modifier = Modifier.fillMaxSize().padding(padding),
            onRetry = viewModel::refresh,
            emptyIcon = Icons.Outlined.CreditCard,
            emptyTitle = "Card not found",
            emptyDescription = "This card is no longer on your account. It may have been " +
                "cancelled, or the link may be out of date.",
        ) { card ->
            CardDetailBody(card)
        }
    }
}

@Composable
private fun CardDetailBody(card: VirtualCard) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
                start = GagaDimens.space16,
                end = GagaDimens.space16,
                top = GagaDimens.space12,
                bottom = GagaDimens.space32,
            ),
        verticalArrangement = Arrangement.spacedBy(GagaDimens.space16),
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                Modifier.fillMaxWidth().padding(GagaDimens.space20),
                verticalArrangement = Arrangement.spacedBy(GagaDimens.space8),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        card.brandLabel,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.weight(1f),
                    )
                    Surface(shape = RoundedCornerShape(50), color = MaterialTheme.colorScheme.surface) {
                        Text(
                            card.status.label,
                            style = MaterialTheme.typography.labelSmall,
                            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                }
                Text(
                    card.maskedNumber,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    card.expiryLabel?.let { "Expires $it" } ?: "Expiry not provided",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        MessengerSectionCard(title = "Card facts") {
            DetailRow("Status", card.status.label)
            HorizontalDivider(Modifier.padding(vertical = GagaDimens.space8))
            DetailRow("Brand", card.brandLabel)
            HorizontalDivider(Modifier.padding(vertical = GagaDimens.space8))
            DetailRow("Last four digits", card.last4 ?: "Not provided")
            HorizontalDivider(Modifier.padding(vertical = GagaDimens.space8))
            DetailRow("Expiry", card.expiryLabel ?: "Not provided")
            HorizontalDivider(Modifier.padding(vertical = GagaDimens.space8))
            DetailRow("Currency", card.currency?.uppercase() ?: "Not provided")
            HorizontalDivider(Modifier.padding(vertical = GagaDimens.space8))
            DetailRow("Daily limit", card.dailyLimit ?: "Set by the issuer")
            if (card.createdAt > 0L) {
                HorizontalDivider(Modifier.padding(vertical = GagaDimens.space8))
                DetailRow("Issued", formatIssuedAt(card.createdAt))
            }
        }

        if (card.status.isTerminal) {
            MessengerSectionCard(
                title = "This card is ${card.status.label.lowercase()}",
                subtitle = "It can no longer be used for payments.",
            ) {
                Text(
                    "A cancelled or failed card stays visible for your records only. " +
                        "Nothing further will be charged to it.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }

        Surface(
            shape = MaterialTheme.shapes.medium,
            color = MaterialTheme.colorScheme.surfaceVariant,
        ) {
            Row(
                Modifier.fillMaxWidth().padding(GagaDimens.space16),
                horizontalArrangement = Arrangement.spacedBy(GagaDimens.space12),
                verticalAlignment = Alignment.Top,
            ) {
                Icon(
                    Icons.Outlined.Lock,
                    null,
                    Modifier.size(18.dp),
                    tint = MaterialTheme.colorScheme.primary,
                )
                Column(verticalArrangement = Arrangement.spacedBy(GagaDimens.space4)) {
                    Text(
                        "GaGa does not store your card number",
                        fontWeight = FontWeight.SemiBold,
                    )
                    Text(
                        "The full number and CVV live with the card issuer. GaGa keeps only " +
                            "what you see on this screen. If you need the full number, use the " +
                            "issuer's own app or website.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        }
    }
}

@Composable
private fun DetailRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
        Text(value, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
    }
}

/**
 * Formats the issue timestamp as a plain `YYYY-MM-DD` date.
 *
 * `minSdk` is 26, so `java.time` is available without desugaring. The value is
 * cosmetic, so an out-of-range timestamp degrades to a neutral label instead of
 * throwing inside composition.
 */
internal fun formatIssuedAt(epochMillis: Long): String {
    if (epochMillis <= 0L) return "Not provided"
    return runCatching {
        val date = Instant.ofEpochMilli(epochMillis).atZone(ZoneId.systemDefault()).toLocalDate()
        "%04d-%02d-%02d".format(date.year, date.monthValue, date.dayOfMonth)
    }.getOrDefault("Not provided")
}
