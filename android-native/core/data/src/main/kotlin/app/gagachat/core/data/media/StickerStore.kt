package app.gagachat.core.data.media

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import app.gagachat.core.common.di.ApplicationScope
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import javax.inject.Inject
import javax.inject.Singleton

private val Context.stickerDataStore: DataStore<Preferences> by preferencesDataStore(
    name = "gaga_stickers",
)

/**
 * Remembers the stickers a user actually uses, most-recent first.
 *
 * The tray opens on "Recent" because scrolling a grid to find the same sticker
 * for the fifth time is the single most common complaint about sticker pickers.
 * Recents are capped at [MAX_RECENTS] so the section stays a shortcut rather
 * than a second full grid.
 *
 * Reads are synchronous from an in-memory cache (the tray needs a value on the
 * first frame); DataStore is the durable copy and is rehydrated at start-up, so
 * the list survives process death.
 */
@Singleton
class StickerStore @Inject constructor(
    @ApplicationContext private val context: Context,
    @ApplicationScope private val applicationScope: CoroutineScope,
) {

    private val recentsFlow = MutableStateFlow<List<String>>(emptyList())

    /** Recently-used sticker asset paths, most recent first. */
    val recents: StateFlow<List<String>> = recentsFlow.asStateFlow()

    init {
        applicationScope.launch {
            runCatching { context.stickerDataStore.data.first()[RECENTS] }
                .getOrNull()
                ?.let { recentsFlow.value = decode(it) }
        }
    }

    /** Records a use and moves the sticker to the front of the recents list. */
    fun recordUse(assetPath: String) {
        val updated = (listOf(assetPath) + recentsFlow.value.filterNot { it == assetPath })
            .take(MAX_RECENTS)
        if (updated == recentsFlow.value) return
        recentsFlow.value = updated
        applicationScope.launch {
            runCatching {
                context.stickerDataStore.edit { it[RECENTS] = encode(updated) }
            }
        }
    }

    /** Clears the recents section. */
    fun clear() {
        recentsFlow.value = emptyList()
        applicationScope.launch {
            runCatching { context.stickerDataStore.edit { it.remove(RECENTS) } }
        }
    }

    // Asset paths never contain a comma, so a comma-separated list is safe and
    // avoids pulling a JSON codec into this module for one small string.
    private fun encode(paths: List<String>): String = paths.joinToString(",")

    private fun decode(raw: String): List<String> =
        raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }

    private companion object {
        const val MAX_RECENTS = 24
        val RECENTS = stringPreferencesKey("recent_stickers")
    }
}
