package app.gagachat.feature.chat.presentation.components

import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * On-device document translation workflow for PDF attachments.
 *
 * The pipeline is deliberately boring and honest:
 *
 *  1. Open the PDF with the platform [PdfRenderer] (no extra dependency).
 *  2. Render each page to a bitmap and run ML Kit's Latin text recogniser on it.
 *     Everything happens on the device; the document is never uploaded.
 *  3. Hand the recognised text to the existing [TranslateDialog], which sends
 *     only text to the configured translation provider, after an explicit
 *     confirmation step inside that dialog.
 *
 * Limits are surfaced rather than hidden: only the first [MAX_PAGES] pages are
 * scanned, the extracted text is capped at [MAX_CHARS], and encrypted or
 * non-PDF files fail with a plain explanation instead of a silent no-op.
 */
private const val MAX_PAGES = 12
private const val MAX_CHARS = 20_000

/** True when [name] is a PDF we can hand to [PdfRenderer]. */
fun isTranslatableDocument(name: String?): Boolean {
    val lower = name?.lowercase(Locale.US).orEmpty()
    return lower.endsWith(".pdf")
}

@Composable
fun DocumentTranslationDialog(file: File, onDismiss: () -> Unit) {
    val clipboard = LocalClipboardManager.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var text by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var page by remember { mutableIntStateOf(0) }
    var total by remember { mutableIntStateOf(0) }
    var translate by remember { mutableStateOf(false) }
    var confirmTranslate by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text("Translate document") },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "GaGa reads the text of this PDF on your device, then sends only that " +
                        "text to your translation provider. The file itself is never uploaded.",
                )
                Text(
                    "Scans up to $MAX_PAGES pages. Scanned photos of text work; handwriting " +
                        "and non-Latin scripts may not be recognised.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (total > 0 && busy) {
                    Text(
                        "Reading page $page of $total",
                        style = MaterialTheme.typography.bodySmall,
                    )
                    LinearProgressIndicator(
                        progress = { if (total == 0) 0f else page.toFloat() / total.toFloat() },
                        modifier = Modifier.fillMaxWidth(),
                    )
                } else if (busy) {
                    LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                }
                error?.let { message ->
                    Text(message, color = MaterialTheme.colorScheme.error)
                    TextButton(onClick = { error = null }) { Text("Try again") }
                }
                if (text.isNotBlank()) {
                    SelectionContainer { Text(text) }
                    Text(
                        "Nothing has been sent yet. Copy the text, or continue to translation.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = { clipboard.setText(AnnotatedString(text)) }) {
                        Text("Copy text")
                    }
                    TextButton(onClick = { confirmTranslate = true }) { Text("Translate text") }
                }
            }
        },
        confirmButton = {
            if (text.isBlank()) {
                TextButton(
                    enabled = !busy,
                    onClick = {
                        busy = true
                        error = null
                        text = ""
                        page = 0
                        total = 0
                        scope.launch {
                            try {
                                val result = extractPdfText(file) { current, count ->
                                    page = current
                                    total = count
                                }
                                text = result
                                if (result.isBlank()) {
                                    error = "No readable text found in the first $MAX_PAGES pages."
                                }
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (passwordProtected: SecurityException) {
                                error = "This PDF is password protected, so its text can't be read."
                            } catch (_: Exception) {
                                error = "Couldn't read this PDF. Try opening it in another app."
                            } finally {
                                busy = false
                            }
                        }
                    },
                ) { Text(if (busy) "Reading\u2026" else "Read document") }
            } else {
                TextButton(onClick = onDismiss) { Text("Close") }
            }
        },
        dismissButton = {
            if (text.isBlank()) TextButton(enabled = !busy, onClick = onDismiss) { Text("Cancel") }
        },
    )

    if (confirmTranslate) {
        AlertDialog(
            onDismissRequest = { confirmTranslate = false },
            title = { Text("Translate extracted text?") },
            text = {
                Text(
                    "The extracted text will be sent to the configured translation service. " +
                        "The document stays on this device.",
                )
            },
            confirmButton = {
                TextButton(onClick = { confirmTranslate = false; translate = true }) { Text("Translate") }
            },
            dismissButton = {
                TextButton(onClick = { confirmTranslate = false }) { Text("Cancel") }
            },
        )
    }
    if (translate) TranslateDialog(originalText = text, onDismiss = { translate = false })
}

/**
 * Renders the first [MAX_PAGES] pages of [file] and OCRs each one.
 *
 * Runs on [Dispatchers.IO] because both rendering and recognition are blocking.
 * [onProgress] reports `(pagesDone, pagesTotal)` so the caller can show a real
 * determinate progress bar instead of an indefinite spinner.
 */
private suspend fun extractPdfText(
    file: File,
    onProgress: (done: Int, total: Int) -> Unit,
): String = withContext(Dispatchers.IO) {
    val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
    var descriptor: ParcelFileDescriptor? = null
    var renderer: PdfRenderer? = null
    try {
        val opened = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
        descriptor = opened
        // A non-null local keeps every page call smart-castable while the
        // nullable vars above stay available to the cleanup block.
        val pdf = PdfRenderer(opened)
        renderer = pdf
        val pages = minOf(pdf.pageCount, MAX_PAGES)
        onProgress(0, pages)
        val builder = StringBuilder()
        for (index in 0 until pages) {
            if (builder.length >= MAX_CHARS) break
            val page = pdf.openPage(index)
            try {
                // 2x scale keeps small print legible without blowing up memory.
                val width = (page.width * 2).coerceAtLeast(1)
                val height = (page.height * 2).coerceAtLeast(1)
                val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
                try {
                    // PDF pages are transparent by default; white avoids the
                    // recogniser treating everything as dark-on-dark.
                    bitmap.eraseColor(Color.WHITE)
                    page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                    val recognised = recognizer.process(InputImage.fromBitmap(bitmap, 0)).await()
                    if (recognised.text.isNotBlank()) {
                        builder.append(recognised.text.trim()).append("\n\n")
                    }
                } finally {
                    bitmap.recycle()
                }
            } finally {
                page.close()
            }
            onProgress(index + 1, pages)
        }
        builder.toString().trim().take(MAX_CHARS)
    } finally {
        runCatching { renderer?.close() }
        runCatching { descriptor?.close() }
        runCatching { recognizer.close() }
    }
}
