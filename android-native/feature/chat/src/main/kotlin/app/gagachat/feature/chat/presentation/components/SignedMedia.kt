package app.gagachat.feature.chat.presentation.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.gagachat.core.common.network.NetworkMonitor
import app.gagachat.core.data.preferences.MediaDownloadPolicy
import app.gagachat.core.data.preferences.SettingsPreferences
import app.gagachat.core.network.storage.MediaUrlResolver
import dagger.hilt.EntryPoint
import dagger.hilt.InstallIn
import dagger.hilt.android.EntryPointAccessors
import dagger.hilt.components.SingletonComponent

/** Hilt access point so a feature composable can reach the app-scoped resolver. */
@EntryPoint
@InstallIn(SingletonComponent::class)
interface MediaResolverEntryPoint {
    fun sessionStore(): app.gagachat.core.network.session.SessionStore
    fun mediaUrlResolver(): MediaUrlResolver
    fun settingsPreferences(): SettingsPreferences
    fun networkMonitor(): NetworkMonitor
}

/**
 * F18: returns a URL that can be handed straight to Coil / VideoView / MediaPlayer.
 *
 * Local paths and `content://` URIs pass through untouched; a remote URL that
 * points at a private bucket (`chat-media`, `voice-messages`) is exchanged for a
 * short-lived signed URL. While the token is being minted the previous value is
 * returned (null on first load), so the caller just shows its loading state.
 */
@Composable
fun rememberSignedMediaUrl(raw: String?, autoDownload: Boolean = true, refreshKey: Int = 0): String? {
    val context = LocalContext.current
    val resolver = remember(context) {
        EntryPointAccessors.fromApplication(
            context.applicationContext,
            MediaResolverEntryPoint::class.java,
        ).mediaUrlResolver()
    }

    // Decide first, then branch. Every remember/LaunchedEffect below must run on
    // every composition: returning early before a remember (as this function
    // used to) changes the number of slots the composable occupies whenever
    // `raw` or `autoDownload` flips, which corrupts the slot table.
    //
    // When auto-download is disabled (or the network is metered under a Wi-Fi-only
    // policy) we deliberately do NOT mint a signed URL, because minting *is* the
    // network step. The caller renders a "tap to load" affordance instead.
    val action = mediaUrlAction(raw, autoDownload) { resolver.isPrivateStorageUrl(it) }

    // Seed with the raw value for pass-through references so nothing flickers.
    var resolved by remember(raw) {
        mutableStateOf(if (action == MediaUrlAction.PASS_THROUGH) raw else null)
    }
    LaunchedEffect(raw, refreshKey, action) {
        val value = raw
        resolved = when {
            action == MediaUrlAction.WITHHOLD -> null
            value == null -> null
            action == MediaUrlAction.PASS_THROUGH -> value
            else -> resolver.resolve(value, forceRefresh = refreshKey > 0)
        }
    }
    return resolved
}

/**
 * Whether chat media may be fetched automatically right now, honouring the
 * "Data & Storage" preferences (Master Spec §C):
 *
 *  - the master **Auto-download media** switch, and
 *  - the **When to auto-download** policy (Always / Wi-Fi only / Never).
 *
 * The decision is reactive: toggling a setting, losing connectivity, or moving
 * between Wi-Fi and mobile data re-evaluates it and re-renders the bubbles.
 * `Never` (or the master switch off) always wins; `Wi-Fi only` blocks metered
 * networks; `Always` permits everything while online.
 */
@Composable
fun rememberAutoDownloadAllowed(): Boolean {
    val context = LocalContext.current
    val entryPoint = remember(context) {
        EntryPointAccessors.fromApplication(
            context.applicationContext,
            MediaResolverEntryPoint::class.java,
        )
    }
    val prefs = remember(entryPoint) { entryPoint.settingsPreferences() }
    val monitor = remember(entryPoint) { entryPoint.networkMonitor() }

    val enabled by prefs.autoDownloadEnabled.collectAsStateWithLifecycle(initialValue = true)
    val policy by prefs.mediaPolicy.collectAsStateWithLifecycle(initialValue = MediaDownloadPolicy.WIFI)
    val liteMode by prefs.liteModeEnabled.collectAsStateWithLifecycle(initialValue = false)
    val online by monitor.isOnline.collectAsStateWithLifecycle()
    val metered by monitor.isMetered.collectAsStateWithLifecycle()

    return when {
        // Lite Mode (Signature Features) always wins: it exists precisely to
        // reduce real network use, so nothing is fetched automatically.
        liteMode -> false
        !enabled -> false
        policy == MediaDownloadPolicy.NEVER -> false
        !online -> false
        policy == MediaDownloadPolicy.WIFI -> !metered
        else -> true
    }
}

/**
 * Resolves a list of remote media URLs (multi-photo albums). Order is preserved;
 * entries that are still being signed come back as null so the caller can render
 * its own placeholder rather than a broken image.
 */
@Composable
fun rememberSignedMediaUrls(raw: List<String>, autoDownload: Boolean = true): List<String?> {
    val context = LocalContext.current
    val resolver = remember(context) {
        EntryPointAccessors.fromApplication(
            context.applicationContext,
            MediaResolverEntryPoint::class.java,
        ).mediaUrlResolver()
    }
    // Previously this mapped over `raw` and called rememberSignedMediaUrl inside
    // the lambda. Calling a composable (and therefore remember) inside a loop is
    // a slot-table violation: the number of slots then tracks the list length, so
    // adding or removing an album photo misaligned every subsequent slot. One
    // remember for the whole list keeps the slot count constant, and one effect
    // also collapses N signing round-trips into a single pass.
    var resolved by remember(raw) {
        mutableStateOf(
            raw.map { url ->
                if (mediaUrlAction(url, autoDownload) { resolver.isPrivateStorageUrl(it) } ==
                    MediaUrlAction.PASS_THROUGH
                ) url else null
            },
        )
    }
    LaunchedEffect(raw, autoDownload) {
        resolved = raw.map { url ->
            when (mediaUrlAction(url, autoDownload) { resolver.isPrivateStorageUrl(it) }) {
                MediaUrlAction.PASS_THROUGH -> url
                MediaUrlAction.WITHHOLD -> null
                MediaUrlAction.SIGN -> resolver.resolve(url)
            }
        }
    }
    return resolved
}

/**
 * Returns [path] only while the local file it points at still exists.
 *
 * Optimistic bubbles carry a `localMediaPath` (a cache copy) so the sender sees
 * their own photo/video instantly with no network round-trip. But the OS may
 * reclaim the cache at any time; blindly trusting the path then renders a broken
 * bubble even though a perfectly good signed remote URL is available. Renderers
 * therefore try this first and fall back to the resolved remote URL.
 *
 * `content://` URIs (e.g. a fresh camera capture) are always treated as valid —
 * existence cannot be probed cheaply and they are short-lived by nature.
 */
@Composable
fun rememberExistingLocalMedia(path: String?): String? {
    // The remember below must run unconditionally; a null path simply remembers
    // null. Returning early here would change the slot count when a bubble's
    // local copy appears or is reclaimed by the OS.
    val existing = remember(path) {
        when {
            path.isNullOrBlank() -> null
            !isLocalMediaReference(path) -> null
            path.startsWith("content://") -> path
            path.startsWith("file://") ->
                path.removePrefix("file://").takeIf { java.io.File(it).exists() }?.let { path }
            else -> path.takeIf { java.io.File(it).exists() }
        }
    }
    return existing
}
