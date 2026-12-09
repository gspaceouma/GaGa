package app.gagachat.feature.wallet

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CreditCard
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.gagachat.core.model.VirtualCard
import app.gagachat.core.ui.component.GagaScaffold
import app.gagachat.core.ui.component.MessengerPillButton
import app.gagachat.core.ui.component.MessengerSectionCard
import app.gagachat.core.ui.state.GagaStateHost
import app.gagachat.core.ui.theme.GagaDimens

/**
 * Virtual card screen.
 *
 * Three honest states, driven entirely by the server:
 *
 *  1. **Issued** — the card(s) the user holds, as display metadata only.
 *  2. **Available, none held** — a single "get a card" action.
 *  3. **Not available** — the server's own explanation, plus a waitlist.
 *
 * The screen never shows a card number, never offers funding, and never claims
 * a card exists before the server returned one. See `docs/VIRTUAL_CARD.md`.
 */
@Composable
fun VirtualCardScreen(
    onBack: () -> Unit,
    onOpenCard: (String) -> Unit = {},
    viewModel: VirtualCardViewModel = hiltViewModel(),
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val message by viewModel.message.collectAsStateWithLifecycle()
    val busy by viewModel.busy.collectAsStateWithLifecycle()
    val refreshing by viewModel.refreshing.collectAsStateWithLifecycle()

    var note by rememberSaveable { mutableStateOf("") }
    var noteSent by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) { viewModel.refresh() }

    GagaScaffold(
        title = "Virtual card",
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
            state = state,
            modifier = Modifier.fillMaxSize().padding(padding),
            onRetry = viewModel::refresh,
            emptyIcon = Icons.Outlined.CreditCard,
            emptyTitle = "No card yet",
            emptyDescription = "A virtual card is not available on this account yet.",
        ) { ui ->
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = GagaDimens.space16,
                    end = GagaDimens.space16,
                    top = GagaDimens.space12,
                    bottom = GagaDimens.space32,
                ),
                verticalArrangement = Arrangement.spacedBy(GagaDimens.space16),
            ) {
                if (message != null) {
                    item(key = "message") {
                        Surface(
                            color = MaterialTheme.colorScheme.secondaryContainer,
                            shape = MaterialTheme.shapes.small,
                        ) {
                            Row(
                                Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Icon(
                                    Icons.Outlined.Info,
                                    null,
                                    Modifier.size(18.dp),
                                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                )
                                Text(
                                    message.orEmpty(),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSecondaryContainer,
                                    modifier = Modifier.weight(1f),
                                )
                            }
                        }
                    }
                }

                if (ui.cards.isNotEmpty()) {
                    items(ui.cards.size, key = { ui.cards[it].id }) { index ->
                        val card = ui.cards[index]
                        IssuedCardTile(card = card, onClick = { onOpenCard(card.id) })
                    }
                    item(key = "safety") { CardSafetyNote() }
                } else if (ui.canRequest) {
                    item(key = "request") {
                        MessengerSectionCard(
                            title = "Get a virtual card",
                            subtitle = "Issued by our card partner after identity verification.",
                        ) {
                            Text(
                                "A virtual debit card is issued only after identity verification " +
                                    "is approved. Your card number is held by the issuer, never by GaGa \u2014 " +
                                    "this app only ever shows the last four digits.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Spacer(Modifier.height(GagaDimens.space12))
                            MessengerPillButton(
                                text = if (busy) "Requesting\u2026" else "Request a card",
                                onClick = viewModel::requestCard,
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                    }
                    item(key = "safety") { CardSafetyNote() }
                } else {
                    item(key = "unavailable") {
                        MessengerSectionCard(
                            title = "Cards aren't available yet",
                            subtitle = ui.availability.reason?.let { "Status: $it" },
                        ) {
                            Text(
                                ui.availability.message
                                    ?: "Virtual cards are not available yet. No card is issued and no money moves.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }

                    item(key = "waitlist") {
                        MessengerSectionCard(
                            title = ui.interest?.status?.label ?: "Join the waitlist",
                            subtitle = if (ui.interest != null) {
                                "You'll be notified when cards open on your account."
                            } else {
                                "We'll tell you the moment cards open. Nothing is charged."
                            },
                        ) {
                            if (ui.interest == null) {
                                Text(
                                    "Optional: tell us what you'd use the card for.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Spacer(Modifier.height(GagaDimens.space8))
                                OutlinedTextField(
                                    value = note,
                                    onValueChange = {
                                        // The server caps the note at 280 characters;
                                        // enforcing it here avoids a pointless round trip.
                                        if (it.length <= 280) note = it
                                    },
                                    modifier = Modifier.fillMaxWidth(),
                                    singleLine = false,
                                    maxLines = 3,
                                    enabled = !noteSent && !busy,
                                    placeholder = { Text("Optional note (280 characters)") },
                                    shape = MaterialTheme.shapes.small,
                                )
                                Spacer(Modifier.height(GagaDimens.space12))
                                MessengerPillButton(
                                    text = if (busy) "Saving\u2026" else "Join the waitlist",
                                    onClick = {
                                        noteSent = true
                                        viewModel.joinWaitlist(note.takeIf { it.isNotBlank() })
                                    },
                                    enabled = !busy && !noteSent,
                                    modifier = Modifier.fillMaxWidth(),
                                )
                            } else {
                                Text(
                                    "You're on the list. We'll notify you when a card can be issued.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }

                    item(key = "safety") { CardSafetyNote() }
                }
            }
        }
    }
}

/** One held card, shown as a wallet-style tile. */
@Composable
private fun IssuedCardTile(card: VirtualCard, onClick: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(GagaDimens.space16),
            verticalArrangement = Arrangement.spacedBy(GagaDimens.space8),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    card.brandLabel,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                StatusPill(card)
            }
            Text(
                card.maskedNumber,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(GagaDimens.space16)) {
                card.expiryLabel?.let {
                    Text("Expires $it", style = MaterialTheme.typography.bodySmall)
                }
                card.dailyLimit?.let {
                    Text("Daily limit $it", style = MaterialTheme.typography.bodySmall)
                }
                card.currency?.let {
                    Text(it.uppercase(), style = MaterialTheme.typography.bodySmall)
                }
            }
            TextButton(onClick = onClick) { Text("View details") }
        }
    }
}

@Composable
private fun StatusPill(card: VirtualCard) {
    val container = when {
        card.isUsable -> MaterialTheme.colorScheme.primaryContainer
        else -> MaterialTheme.colorScheme.surface
    }
    Surface(shape = RoundedCornerShape(50), color = container) {
        Text(
            card.status.label,
            style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
        )
    }
}

/**
 * The one thing a user should understand about this feature: the app cannot
 * show, store or transmit a full card number.
 */
@Composable
private fun CardSafetyNote() {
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
                Text("Your card number stays with the issuer", fontWeight = FontWeight.SemiBold)
                Text(
                    "GaGa stores only the last four digits, the brand, the expiry month and year, " +
                        "and your status. There is no screen in this app that can reveal a full " +
                        "card number or CVV.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}
