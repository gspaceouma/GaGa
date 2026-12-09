package app.gagachat.feature.chat.presentation.components

import android.location.Address
import android.location.Geocoder
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.outlined.LocationOn
import androidx.compose.material.icons.outlined.MyLocation
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import app.gagachat.core.model.SavedPlace
import app.gagachat.core.ui.component.MessengerPillButton
import app.gagachat.feature.chat.presentation.LocationPreview
import java.util.Locale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Local geocoder suggestions are not a business-directory API. */
private data class AddressCandidate(val label: String, val detail: String, val lat: Double, val lon: Double)

private fun Address.toCandidate(): AddressCandidate? {
    if (latitude !in -85.0511..85.0511 || longitude !in -180.0..180.0) return null
    val headline = featureName?.takeIf { it.isNotBlank() }
        ?: thoroughfare?.takeIf { it.isNotBlank() }
        ?: locality?.takeIf { it.isNotBlank() }
        ?: getAddressLine(0)?.takeIf { it.isNotBlank() }
        ?: "Location"
    return AddressCandidate(headline, getAddressLine(0).orEmpty(), latitude, longitude)
}

/**
 * WeChat-style in-app location selection with confirmed send.
 * Uses only coarse/fine location already obtained by ChatViewModel, plus the
 * platform geocoder on the IO dispatcher. Empty geocoder results degrade
 * to a manual pin; they never become invented named venues.
 */
@Composable
fun LocationPreviewDialog(
    preview: LocationPreview,
    savedPlaces: List<SavedPlace> = emptyList(),
    isRefreshingLocation: Boolean = false,
    onRefreshLocation: () -> Unit = {},
    onConfirm: (Double, Double) -> Unit,
    onSaveFavourite: (label: String, detail: String, latitude: Double, longitude: Double) -> Unit = { _, _, _, _ -> },
    onDeleteFavourite: (String) -> Unit = {},
    onStartLiveLocation: (() -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    var latitude by remember(preview) { mutableDoubleStateOf(preview.latitude) }
    var longitude by remember(preview) { mutableDoubleStateOf(preview.longitude) }
    var zoom by remember(preview) { mutableIntStateOf(17) }
    var query by remember { mutableStateOf("") }
    var searchBusy by remember { mutableStateOf(false) }
    var showingSearchResults by remember { mutableStateOf(false) }
    var candidates by remember { mutableStateOf<List<AddressCandidate>>(emptyList()) }
    var lookupError by remember { mutableStateOf<String?>(null) }
    var pinLabel by remember { mutableStateOf("Selected map pin") }
    var pinDetail by remember { mutableStateOf("") }
    // True while the label should follow the reverse geocoder (map taps and the
    // captured fix). Picking a search result or saved place pins the label.
    var pinAuto by remember { mutableStateOf(true) }
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    LaunchedEffect(preview) {
        // A refreshed device fix replaces any previously searched/custom pin.
        pinAuto = true
        showingSearchResults = false
        pinLabel = "Current location"
        pinDetail = ""
        candidates = emptyList()
        lookupError = null
    }

    // Nearby reverse-address suggestions, not unverified commercial venues.
    LaunchedEffect(latitude, longitude, showingSearchResults) {
        if (showingSearchResults) return@LaunchedEffect
        delay(450)
        val selectedLat = latitude
        val selectedLng = longitude
        val found = withContext(Dispatchers.IO) {
            @Suppress("DEPRECATION")
            runCatching {
                Geocoder(context, Locale.getDefault())
                    .getFromLocation(selectedLat, selectedLng, 5)
                    .orEmpty()
                    .mapNotNull { it.toCandidate() }
            }.getOrDefault(emptyList())
        }
        candidates = found.distinctBy { it.label to it.detail }.take(5)
        if (pinAuto) {
            found.firstOrNull()?.let { first ->
                pinLabel = first.label
                pinDetail = first.detail
            }
        }
    }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                modifier = Modifier.fillMaxSize()
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .windowInsetsPadding(WindowInsets.navigationBars)
                    .imePadding(),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    TextButton(onClick = onDismiss) { Text("Cancel") }
                    Text("Send location", style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f),
                        maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Button(
                        onClick = { onConfirm(latitude, longitude) },
                        enabled = !searchBusy && latitude.isFinite() && longitude.isFinite(),
                        shape = RoundedCornerShape(50),
                        contentPadding = PaddingValues(horizontal = 20.dp, vertical = 8.dp),
                    ) { Text("Send", fontWeight = FontWeight.SemiBold) }
                }
                val usesCapturedFix = kotlin.math.abs(latitude - preview.latitude) < 0.00001 &&
                    kotlin.math.abs(longitude - preview.longitude) < 0.00001
                val accuracy = preview.accuracyMeters
                val fixAgeSeconds = (preview.ageMillis / 1000).coerceAtLeast(0)
                Text(
                    text = if (usesCapturedFix) {
                        val accuracyText = accuracy?.let { " · ±${it.toInt()} m accuracy" }.orEmpty()
                        "Position captured ${fixAgeSeconds}s ago${accuracyText}"
                    } else {
                        "Custom map pin · not your live position"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                )
                if (usesCapturedFix && (fixAgeSeconds > 120 || accuracy == null || accuracy > 200f)) {
                    val warning = when {
                        fixAgeSeconds > 120 -> "This location fix is old. Refresh your position before sharing."
                        accuracy == null -> "GPS accuracy is unavailable. Refresh your position or adjust the map pin."
                        else -> "Low-accuracy GPS fix — refresh or move the pin before sharing."
                    }
                    Text(
                        warning,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 2.dp),
                    )
                }
                Box(Modifier.fillMaxWidth().weight(1f)) {
                    GagaTiledMap(
                        latitude = latitude, longitude = longitude, zoom = zoom,
                        onSelected = { lat, lng ->
                            latitude = lat
                            longitude = lng
                            showingSearchResults = false
                            pinAuto = true
                            pinLabel = "Selected map pin"
                            pinDetail = ""
                            lookupError = null
                        },
                        modifier = Modifier.fillMaxSize(),
                        onZoomChanged = { zoom = it },
                    )
                    Column(Modifier.align(Alignment.BottomEnd).padding(12.dp)) {
                        FilledTonalIconButton(onClick = { zoom = (zoom + 1).coerceAtMost(MAP_MAX_ZOOM) }) {
                            Icon(Icons.Default.Add, contentDescription = "Zoom in")
                        }
                        FilledTonalIconButton(onClick = { zoom = (zoom - 1).coerceAtLeast(MAP_MIN_ZOOM) }) {
                            Icon(Icons.Outlined.Remove, contentDescription = "Zoom out")
                        }
                        FilledTonalIconButton(
                            onClick = onRefreshLocation,
                            enabled = !isRefreshingLocation,
                        ) {
                            if (isRefreshingLocation) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(20.dp),
                                    strokeWidth = 2.dp,
                                )
                            } else {
                                Icon(Icons.Outlined.MyLocation, contentDescription = "Refresh current location")
                            }
                        }
                    }
                }
                Surface(tonalElevation = 3.dp, shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp)) {
                    Column(
                        modifier = Modifier.fillMaxWidth().heightIn(max = 335.dp)
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalArrangement = Arrangement.spacedBy(5.dp),
                    ) {
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                            Text(pinLabel, modifier = Modifier.weight(1f), maxLines = 2,
                                overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    IconButton(
                        onClick = { onSaveFavourite(pinLabel, pinDetail, latitude, longitude) },
                        enabled = !searchBusy && latitude.isFinite() && longitude.isFinite(),
                    ) {
                        Icon(Icons.Outlined.BookmarkAdd, contentDescription = "Save this place")
                    }
                        }
                        app.gagachat.core.ui.component.GagaSearchBar(
                            query = query,
                            onQueryChange = { query = it.take(160) },
                            modifier = Modifier.fillMaxWidth(),
                            placeholder = "Search for location",
                            trailingAction = {
                                TextButton(
                                    enabled = query.isNotBlank() && !searchBusy,
                                    onClick = {
                                        searchBusy = true
                                        lookupError = null
                                        val requested = query.trim()
                                        scope.launch {
                                            val matches = withContext(Dispatchers.IO) {
                                                @Suppress("DEPRECATION")
                                                runCatching {
                                                    Geocoder(context, Locale.getDefault())
                                                        .getFromLocationName(requested, 8)
                                                        .orEmpty().mapNotNull { it.toCandidate() }
                                                }.getOrDefault(emptyList())
                                            }
                                            searchBusy = false
                                            if (matches.isEmpty()) {
                                                lookupError = "No matching address. Tap the map to select a pin."
                                            } else {
                                                candidates = matches.distinctBy { it.label to it.detail }
                                                showingSearchResults = true
                                                pinAuto = false
                                                latitude = candidates.first().lat
                                                longitude = candidates.first().lon
                                                pinLabel = candidates.first().label
                                                pinDetail = candidates.first().detail
                                                // Reverse results may update automatically on map changes.
                                            }
                                        }
                                    },
                                ) { Text("Find") }
                            },
                        )
                        if (searchBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        lookupError?.let {
                            Text(it, color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall)
                        }
                        if (savedPlaces.isNotEmpty()) {
                            Text("Your saved places",
                                fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.titleSmall)
                        }
                        if (savedPlaces.isEmpty() && candidates.isEmpty() && !searchBusy) {
                            Text(
                                text = "No saved places yet. Search for an address or tap the map to drop a pin.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 6.dp),
                            )
                        }
                        LazyColumn(modifier = Modifier.fillMaxWidth().heightIn(max = 205.dp)) {
                            items(savedPlaces, key = { "fav:${it.id}" }) { place ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        latitude = place.latitude
                                        longitude = place.longitude
                                        showingSearchResults = true
                                        pinAuto = false
                                        pinLabel = place.label
                                        pinDetail = place.detail
                                        lookupError = null
                                    }.padding(vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(Icons.Default.Star, contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary,
                                        modifier = Modifier.size(20.dp))
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(place.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(
                                            place.detail.ifBlank { place.coordinateLabel },
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    IconButton(onClick = { onDeleteFavourite(place.id) }) {
                                        Icon(Icons.Default.Delete, contentDescription = "Delete saved place",
                                            modifier = Modifier.size(18.dp))
                                    }
                                }
                            }
                            item {
                                Row(
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        pinAuto = true
                                        pinLabel = "Selected map pin"
                                        pinDetail = ""
                                    }.padding(vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Icon(Icons.Outlined.LocationOn, contentDescription = null,
                                        tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.width(12.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(pinLabel, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(String.format(Locale.US,"%.5f, %.5f", latitude, longitude),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                }
                            }
                            items(candidates, key = { "${it.lat}:${it.lon}:${it.label}" }) { place ->
                                Row(
                                    modifier = Modifier.fillMaxWidth().clickable {
                                        latitude = place.lat
                                        longitude = place.lon
                                        showingSearchResults = true
                                        pinAuto = false
                                        pinLabel = place.label
                                        pinDetail = place.detail
                                        lookupError = null
                                    }.padding(vertical = 10.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Spacer(Modifier.width(36.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(place.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        Text(place.detail, style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 2, overflow = TextOverflow.Ellipsis)
                                    }
                                }
                            }
                        }
                        if (onStartLiveLocation != null) {
                            MessengerPillButton(
                                text = "Share live location instead",
                                icon = Icons.Outlined.MyLocation,
                                filled = false,
                                onClick = onStartLiveLocation,
                                modifier = Modifier.fillMaxWidth(),
                            )
                        }
                        Text("Location is sent only after you tap Send.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
            }
        }
    }
}
