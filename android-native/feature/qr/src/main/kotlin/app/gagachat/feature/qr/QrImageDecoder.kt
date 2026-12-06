package app.gagachat.feature.qr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.GlobalHistogramBinarizer
import com.google.zxing.common.HybridBinarizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Reads a user-selected QR image. Uses Android's URI grant, not media-library
 * permission.
 *
 * Photos are harder than a live camera frame: they can be huge, blurry, dark,
 * or contain a small code in a corner. We therefore decode in two passes
 * (down-sampled first for speed, then at up to full resolution) and try both
 * the hybrid and global-histogram binarizers.
 */
object QrImageDecoder {

    private const val MAX_PASS_ONE = 1600
    private const val MAX_PASS_TWO = 3200

    suspend fun decode(context: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        runCatching {
            val resolver = context.contentResolver
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            val hasStream = resolver.openInputStream(uri)?.use {
                BitmapFactory.decodeStream(it, null, bounds)
                true
            } ?: false
            if (!hasStream) return@runCatching null
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null

            val passes = buildList {
                add(MAX_PASS_ONE)
                if (bounds.outWidth > MAX_PASS_ONE || bounds.outHeight > MAX_PASS_ONE) {
                    add(MAX_PASS_TWO)
                }
            }
            val reader = MultiFormatReader().apply {
                setHints(
                    mapOf(
                        DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                        DecodeHintType.TRY_HARDER to true,
                        DecodeHintType.ALSO_INVERTED to true,
                        DecodeHintType.CHARACTER_SET to "UTF-8",
                    ),
                )
            }
            for (maxEdge in passes) {
                val bitmap = readBitmap(resolver, uri, bounds, maxEdge) ?: continue
                try {
                    decodeBitmap(bitmap, reader)?.let { return@runCatching it }
                } finally {
                    bitmap.recycle()
                }
            }
            null
        }.getOrNull()
    }

    private fun readBitmap(
        resolver: android.content.ContentResolver,
        uri: Uri,
        bounds: BitmapFactory.Options,
        maxEdge: Int,
    ): Bitmap? {
        var sample = 1
        while (bounds.outWidth / sample > maxEdge || bounds.outHeight / sample > maxEdge) {
            sample *= 2
        }
        val options = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        return resolver.openInputStream(uri)?.use {
            BitmapFactory.decodeStream(it, null, options)
        }
    }

    private fun decodeBitmap(bitmap: Bitmap, reader: MultiFormatReader): String? {
        val width = bitmap.width
        val height = bitmap.height
        if (width <= 0 || height <= 0) return null
        val pixels = IntArray(width * height)
        bitmap.getPixels(pixels, 0, width, 0, 0, width, height)
        val source = RGBLuminanceSource(width, height, pixels)
        // Hybrid handles uneven lighting; the global histogram is a useful
        // fallback for flat, high-contrast screenshots.
        val binarizers = listOf(HybridBinarizer(source), GlobalHistogramBinarizer(source))
        for (binarizer in binarizers) {
            runCatching {
                return reader.decodeWithState(BinaryBitmap(binarizer)).text
            }
            reader.reset()
        }
        return null
    }
}
