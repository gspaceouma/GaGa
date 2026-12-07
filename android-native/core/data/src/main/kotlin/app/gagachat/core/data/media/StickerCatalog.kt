package app.gagachat.core.data.media

import android.content.Context
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import javax.inject.Inject
import javax.inject.Singleton

/**
 * One sticker in a bundled pack.
 *
 * [assetPath] is the fully-qualified path inside the APK assets, e.g.
 * `stickers/pack1/smile.png`. It doubles as the stable identity of the sticker
 * for the recents list, so a sticker is remembered across releases even if the
 * pack order changes.
 */
data class Sticker(
    val id: String,
    val assetPath: String,
    val tags: List<String> = emptyList(),
)

/** A bundled sticker pack declared by `assets/stickers/<pack>/manifest.json`. */
data class StickerPack(
    val id: String,
    val name: String,
    val stickers: List<Sticker>,
)

/**
 * Reads the sticker packs that ship inside the APK.
 *
 * Packs are plain folders under `assets/stickers/`, each with a `manifest.json`.
 * Nothing is downloaded, so the tray works on a cold, offline install - which
 * matters because a sticker picker that needs a network round-trip before it
 * shows anything feels broken.
 *
 * The manifest is parsed with the plain JSON tree API rather than
 * `@Serializable` data classes because `core:data` is an Android library module
 * and the Kotlin serialization compiler plugin is only applied to the JVM
 * library convention, not the Android one. Parsing is done once and cached; the
 * tray is opened repeatedly and re-reading assets on every open is wasted I/O.
 */
@Singleton
class StickerCatalog @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    private val json = Json { ignoreUnknownKeys = true }

    @Volatile
    private var cached: List<StickerPack>? = null

    /** Every bundled pack, in a stable order. */
    suspend fun packs(): List<StickerPack> = cached ?: withContext(Dispatchers.IO) {
        cached ?: load().also { cached = it }
    }

    /** All stickers across all packs, flattened. */
    suspend fun all(): List<Sticker> = packs().flatMap { it.stickers }

    private fun load(): List<StickerPack> {
        val root = runCatching { context.assets.list("stickers") }.getOrNull().orEmpty()
        return root.sorted().mapNotNull { folder -> loadPack(folder) }
    }

    private fun loadPack(folder: String): StickerPack? = runCatching {
        val raw = context.assets.open("stickers/$folder/manifest.json")
            .bufferedReader().use { it.readText() }
        val obj = json.parseToJsonElement(raw).jsonObject
        val packId = obj.str("id") ?: folder
        val packName = obj.str("name") ?: folder
        val stickers = obj["stickers"]?.jsonArray.orEmpty().mapNotNull { element ->
            val entry = element as? JsonObject ?: return@mapNotNull null
            val id = entry.str("id") ?: return@mapNotNull null
            val file = entry.str("file") ?: return@mapNotNull null
            Sticker(
                id = id,
                assetPath = "stickers/$folder/$file",
                tags = entry["tags"]?.jsonArray.orEmpty()
                    .mapNotNull { (it as? JsonPrimitive)?.contentOrNull },
            )
        }
        StickerPack(id = packId, name = packName, stickers = stickers)
    }.getOrNull()

    private fun JsonObject.str(key: String): String? =
        (this[key] as? JsonPrimitive)?.contentOrNull?.takeIf { it.isNotBlank() }

    @Suppress("unused")
    private fun JsonObject.raw(key: String): JsonPrimitive? = this[key]?.jsonPrimitive
}
