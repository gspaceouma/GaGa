package app.gagachat.core.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import app.gagachat.core.common.di.DispatcherProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Re-encodes picked photos before upload.
 *
 * The single source of truth for "how big is a sent photo". It replaces the
 * private `ChatViewModel.compressLargeImage`, which:
 *  - only ran for `MessageType.IMAGE` on the single-send path, so the album
 *    path had a second copy of the same threshold and the two could drift;
 *  - decoded with `inSampleSize` only, so a 2000 px photo stayed 2000 px and
 *    only the JPEG quality changed;
 *  - ignored EXIF orientation, so a portrait camera photo could be uploaded
 *    sideways (BitmapFactory does not apply the EXIF rotation).
 *
 * Everything here is best-effort: any failure returns the original file
 * unchanged, because losing a photo is far worse than sending a large one.
 */
@Singleton
class MediaCompressor @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dispatchers: DispatcherProvider,
) {

    /** The file that should actually be uploaded. */
    data class Compressed(
        val path: String,
        val mime: String,
        val size: Long,
        /** True when [path] points at a newly written cache file. */
        val recompressed: Boolean,
    ) {
        /** The cache file to delete once the upload finishes, or null. */
        fun temporaryFile(): File? = if (recompressed) File(path) else null
    }

    suspend fun compress(
        localPath: String,
        mime: String,
        size: Long,
        policy: MediaCompressionPolicy,
    ): Compressed = withContext(dispatchers.io) {
        compressBlocking(localPath, mime, size, policy)
    }

    private fun compressBlocking(
        localPath: String,
        mime: String,
        size: Long,
        policy: MediaCompressionPolicy,
    ): Compressed {
        val unchanged = Compressed(localPath, mime, size, recompressed = false)
        if (!policy.compresses) return unchanged
        if (size <= policy.skipBelowBytes) return unchanged
        // Only raster photos are re-encoded. A PDF, a video or an audio clip is
        // never touched, and an animated GIF must keep its frames (a JPEG
        // re-encode would freeze it into a single still).
        if (!mime.lowercase().startsWith("image/")) return unchanged
        if (mime.equals("image/gif", ignoreCase = true)) return unchanged
        if (mime.equals("image/heic", ignoreCase = true) || mime.equals("image/heif", ignoreCase = true)) {
            // BitmapFactory cannot decode HEIC on every supported API level, and
            // a failed decode would silently send the original anyway. Let the
            // platform serve it rather than risk a broken re-encode.
            return unchanged
        }

        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(localPath, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return unchanged

            // Decode at the smallest power-of-two sample that still leaves at
            // least the target long edge, so a 12000 px photo never allocates a
            // 500 MB bitmap.
            var sample = 1
            while (
                bounds.outWidth / (sample * 2) >= policy.maxLongEdgePx &&
                bounds.outHeight / (sample * 2) >= policy.maxLongEdgePx
            ) {
                sample *= 2
            }
            val decoded = BitmapFactory.decodeFile(
                localPath,
                BitmapFactory.Options().apply { inSampleSize = sample },
            ) ?: return unchanged

            val oriented = applyExifRotation(localPath, decoded)
            val longest = maxOf(oriented.width, oriented.height)
            val scaled = if (longest > policy.maxLongEdgePx) {
                val ratio = policy.maxLongEdgePx.toFloat() / longest
                Bitmap.createScaledBitmap(
                    oriented,
                    (oriented.width * ratio).toInt().coerceAtLeast(1),
                    (oriented.height * ratio).toInt().coerceAtLeast(1),
                    true,
                )
            } else {
                oriented
            }

            val out = File(
                context.cacheDir,
                "gaga_photo_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(8)}.jpg",
            )
            val wrote = runCatching {
                out.outputStream().use { scaled.compress(Bitmap.CompressFormat.JPEG, policy.jpegQuality, it) }
                out.length() > 0L
            }.getOrDefault(false)

            if (scaled !== oriented) scaled.recycle()
            if (oriented !== decoded) oriented.recycle()
            decoded.recycle()

            // Never make a photo bigger than the original: some already-compressed
            // JPEGs grow when re-encoded at a higher quality.
            if (!wrote || out.length() >= size) {
                out.delete()
                return unchanged
            }
            Compressed(out.absolutePath, "image/jpeg", out.length(), recompressed = true)
        }.getOrDefault(unchanged)
    }

    /**
     * Applies the EXIF orientation tag to the decoded bitmap. Returns the input
     * untouched when there is no tag or the bitmap needs no rotation.
     */
    private fun applyExifRotation(path: String, bitmap: Bitmap): Bitmap = runCatching {
        val orientation = ExifInterface(path).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
        )
        val matrix = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                matrix.postRotate(90f)
                matrix.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                matrix.postRotate(270f)
                matrix.postScale(-1f, 1f)
            }
            else -> return bitmap
        }
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    }.getOrDefault(bitmap)
}
