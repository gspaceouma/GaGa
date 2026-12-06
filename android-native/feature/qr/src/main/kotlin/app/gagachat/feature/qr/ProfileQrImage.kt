package app.gagachat.feature.qr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.net.Uri
import androidx.core.content.ContextCompat
import androidx.core.content.FileProvider
import app.gagachat.core.ui.R
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.OutputStream

/**
 * A plain, high-contrast QR PNG. No storage permission or remote image service.
 *
 * Error correction is set to [ErrorCorrectionLevel.H] (~30% recovery) and the
 * GaGa mark is stamped in the centre on a white rounded tile, matching the
 * on-screen [app.gagachat.core.ui.component.GagaQrCode] so saved and shared QR
 * images are visually identical and still reliably scannable.
 */
internal object ProfileQrImage {
    private const val QR_SIZE = 1024
    private const val LOGO_FRACTION = 0.18f

    fun write(payload: String, stream: OutputStream, logo: Bitmap? = null) {
        require(QrPayload.decodeUserId(payload) != null)
        val matrix = QRCodeWriter().encode(
            payload,
            BarcodeFormat.QR_CODE,
            QR_SIZE,
            QR_SIZE,
            mapOf(
                EncodeHintType.MARGIN to 4,
                EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.H,
            ),
        )
        val pixels = IntArray(matrix.width * matrix.height) { index ->
            if (matrix[index % matrix.width, index / matrix.width]) android.graphics.Color.BLACK
            else android.graphics.Color.WHITE
        }
        val bitmap = Bitmap.createBitmap(pixels, matrix.width, matrix.height, Bitmap.Config.ARGB_8888)
        try {
            val composed = logo?.let { stampLogo(bitmap, it) } ?: bitmap
            try {
                check(composed.compress(Bitmap.CompressFormat.PNG, 100, stream))
            } finally {
                if (composed !== bitmap) composed.recycle()
            }
        } finally {
            bitmap.recycle()
        }
    }

    /** Draws [logo] centred on [qr] inside a white rounded tile with a quiet ring. */
    private fun stampLogo(qr: Bitmap, logo: Bitmap): Bitmap {
        val out = qr.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(out)
        val edge = out.width.toFloat()
        val tile = edge * LOGO_FRACTION
        val ring = tile * 0.16f
        val left = (edge - tile) / 2f
        val top = (edge - tile) / 2f
        val tileRect = RectF(left, top, left + tile, top + tile)

        val tilePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = android.graphics.Color.WHITE }
        val radius = tile * 0.24f
        canvas.drawRoundRect(tileRect, radius, radius, tilePaint)

        val inner = tile - ring * 2
        val logoLeft = left + ring
        val logoTop = top + ring
        val logoRect = RectF(logoLeft, logoTop, logoLeft + inner, logoTop + inner)
        canvas.drawBitmap(logo, null, logoRect, Paint(Paint.ANTI_ALIAS_FLAG).apply { isFilterBitmap = true })
        return out
    }

    private fun loadLogo(context: Context): Bitmap? = runCatching {
        val drawable = ContextCompat.getDrawable(context, R.drawable.ic_gaga_logo) ?: return null
        val size = 512
        Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { bitmap ->
            val canvas = Canvas(bitmap)
            drawable.setBounds(0, 0, size, size)
            drawable.draw(canvas)
        }
    }.getOrNull()

    /** Writes the logo-bearing QR PNG, resolving the brand mark from [context]. */
    fun writeWithLogo(context: Context, payload: String, stream: OutputStream) {
        val logo = loadLogo(context)
        try {
            write(payload, stream, logo)
        } finally {
            logo?.recycle()
        }
    }

    suspend fun shareUri(context: Context, payload: String): Uri = withContext(Dispatchers.IO) {
        val directory = File(context.cacheDir, "profile_qr").apply { mkdirs() }
        // Fixed-size cache: replace the previous exported identity on each share.
        val file = File(directory, "gaga-profile.png")
        val logo = loadLogo(context)
        try {
            file.outputStream().use { write(payload, it, logo) }
        } finally {
            logo?.recycle()
        }
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    }
}
