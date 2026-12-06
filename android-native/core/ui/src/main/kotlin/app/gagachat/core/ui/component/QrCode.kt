package app.gagachat.core.ui.component

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.gagachat.core.ui.R
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel

/**
 * Renders a scannable QR code for [content] entirely in Compose (no Android
 * Bitmap required). Uses ZXing's pure-Java encoder and draws each module as a
 * filled rect, so it scales crisply at any size and respects the theme.
 *
 * The code is always drawn black-on-white regardless of the app theme: camera
 * decoders need that contrast, and a themed (e.g. dark-mode) QR is a common
 * cause of "works for me, never scans for them" bugs.
 *
 * The GaGa brand mark is overlaid in the centre. Error correction defaults to
 * [ErrorCorrectionLevel.H] (~30% module recovery) so the logo — which covers a
 * small fraction of the symbol — never breaks scannability. The logo sits on a
 * white rounded tile whose padding forms a quiet ring so the modules directly
 * around it stay readable.
 *
 * @param errorCorrection ZXing error-correction level. Defaults to
 *   [ErrorCorrectionLevel.H] because the logo overlay is on by default; drop to
 *   [ErrorCorrectionLevel.M] only for bare symbols where density matters.
 * @param contentDescription spoken description for screen readers.
 * @param showLogo draw the centred GaGa mark (default true). Set false for
 *   contexts that must render a bare symbol (e.g. automated decode tests).
 * @param logoFraction logo tile width as a fraction of the QR edge. Kept at
 *   0.18 by default: decoding tests showed 0.22 can cover the central
 *   alignment pattern on long (UUID) payloads and break scanning, while 0.18
 *   decodes reliably at 512-2048 px with H-level error correction.
 */
@Composable
fun GagaQrCode(
    content: String,
    modifier: Modifier = Modifier,
    size: Dp = 240.dp,
    errorCorrection: ErrorCorrectionLevel = ErrorCorrectionLevel.H,
    contentDescription: String = "QR code",
    showLogo: Boolean = true,
    logoFraction: Float = 0.18f,
) {
    val matrix = remember(content, errorCorrection) {
        if (content.isBlank()) {
            null
        } else {
            runCatching {
                val hints = mapOf(
                    EncodeHintType.ERROR_CORRECTION to errorCorrection,
                    // A 4-module quiet zone is part of the QR spec; without it
                    // many scanners fail on a code that touches the card edge.
                    EncodeHintType.MARGIN to 4,
                    EncodeHintType.CHARACTER_SET to "UTF-8",
                )
                QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, 0, 0, hints)
            }.getOrNull()
        }
    }

    val inner = size - 24.dp
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.White)
            .padding(12.dp)
            .clearAndSetSemantics { this.contentDescription = contentDescription },
        contentAlignment = Alignment.Center,
    ) {
        if (matrix == null) {
            Text(
                text = "Unable to render QR",
                style = MaterialTheme.typography.bodySmall,
                color = Color.Black,
            )
            return@Box
        }
        Canvas(modifier = Modifier.size(inner)) {
            val modules = matrix.width
            val cell = minOf(this.size.width, this.size.height) / modules
            // Overlap adjacent modules by a hair so GPU rounding never leaves
            // faint white seams between cells (which can break decoding).
            val bleed = if (cell > 2f) 0.5f else 0f
            for (x in 0 until modules) {
                for (y in 0 until modules) {
                    if (matrix.get(x, y)) {
                        drawRect(
                            color = Color.Black,
                            topLeft = Offset(x * cell, y * cell),
                            size = Size(cell + bleed, cell + bleed),
                        )
                    }
                }
            }
        }
        if (showLogo) {
            val tile = inner * logoFraction
            val ring = tile * 0.16f
            Box(
                modifier = Modifier
                    .size(tile)
                    .clip(RoundedCornerShape(tile * 0.24f))
                    .background(Color.White)
                    .padding(ring),
                contentAlignment = Alignment.Center,
            ) {
                Image(
                    painter = painterResource(R.drawable.ic_gaga_logo),
                    contentDescription = "GaGa",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .size(tile - ring * 2)
                        .clip(RoundedCornerShape(tile * 0.2f)),
                )
            }
        }
    }
}
