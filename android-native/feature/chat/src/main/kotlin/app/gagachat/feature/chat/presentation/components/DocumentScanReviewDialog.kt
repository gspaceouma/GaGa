package app.gagachat.feature.chat.presentation.components

import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.withContext
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import com.google.mlkit.vision.text.chinese.ChineseTextRecognizerOptions
import java.io.File
import java.io.FileOutputStream

/**
 * Review of the multi-page scan. OCR is local and page ordered. Translation is
 * a separate, explicit cloud-consent flow. The original PDF is never modified.
 */
@Composable
fun DocumentScanReviewDialog(
    pdfUri: Uri,
    pageCount: Int,
    pageImages: List<Uri>,
    onDismiss: () -> Unit,
    onSendOriginal: (Uri) -> Unit,
    onSendTranslated: (Uri) -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var script by remember { mutableIntStateOf(0) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(0) }
    var extracted by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    var showTranslate by remember { mutableStateOf(false) }
    var translatedPdf by remember { mutableStateOf<Uri?>(null) }
    var exporting by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Scanned document") },
        text = {
            Column(
                modifier = Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("$pageCount page(s) scanned. The original PDF remains unchanged.")
                Text("Choose the script used in this document. Bengali OCR is not enabled in this build; do not select Latin for Bangla text.")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(selected = script == 0, onClick = { if (!busy) script = 0 }, label = { Text("Latin") })
                    FilterChip(selected = script == 1, onClick = { if (!busy) script = 1 }, label = { Text("Chinese") })
                }
                Button(
                    enabled = !busy && pageImages.isNotEmpty(),
                    onClick = {
                        busy = true
                        progress = 0
                        error = null
                        extracted = ""
                        scope.launch {
                            val recognizer = if (script == 1) {
                                TextRecognition.getClient(ChineseTextRecognizerOptions.Builder().build())
                            } else {
                                TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                            }
                            try {
                                val text = StringBuilder()
                                for ((index, uri) in pageImages.take(50).withIndex()) {
                                    if (text.length >= 80_000) break
                                    val pageText = withContext(Dispatchers.IO) {
                                        val image = InputImage.fromFilePath(context, uri)
                                        recognizer.process(image).await().text
                                    }
                                    text.append("Page ${index + 1}\n")
                                    text.append(pageText.take(20_000))
                                    text.append("\n\n")
                                    progress = index + 1
                                }
                                extracted = text.toString().take(80_000)
                                if (extracted.isBlank()) error = "No readable text was found. Try a clearer scan or another script."
                            } catch (cancelled: kotlinx.coroutines.CancellationException) {
                                throw cancelled
                            } catch (_: Exception) {
                                error = "Text extraction failed. Check the scan and try again."
                            } finally {
                                recognizer.close()
                                busy = false
                            }
                        }
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) { Text(if (busy) "Extracting page $progress of $pageCount…" else "Extract text from all pages") }
                if (busy) CircularProgressIndicator()
                error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                if (extracted.isNotBlank()) {
                    Text("Extracted text", style = MaterialTheme.typography.titleSmall)
                    SelectionContainer { Text(extracted) }
                    Text("Review OCR carefully before translating. Numbers, names, stamps and tables may require correction.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(onClick = { showTranslate = true }, modifier = Modifier.fillMaxWidth()) {
                        Text("Translate extracted document")
                    }
                }
                translatedPdf?.let {
                    Text("Translated PDF is ready.", color = MaterialTheme.colorScheme.primary)
                    Button(onClick = { onSendTranslated(it) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Send translated PDF to this chat")
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onSendOriginal(pdfUri) }) { Text("Send original PDF") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )

    if (showTranslate && extracted.isNotBlank()) {
        TranslateDialog(
            originalText = extracted,
            onDismiss = { showTranslate = false },
            onTranslationReady = { translated ->
                if (!exporting) {
                    exporting = true
                    scope.launch {
                        val result = withContext(Dispatchers.IO) {
                            runCatching { writeTranslatedPdf(context.cacheDir, translated) }
                        }
                        result.onSuccess { translatedPdf = Uri.fromFile(it) }
                            .onFailure { error = "Could not export translated PDF. Please retry." }
                        exporting = false
                    }
                }
            },
        )
    }
}

private fun writeTranslatedPdf(cacheDir: File, text: String): File {
    require(text.isNotBlank() && text.length <= 80_000) { "Document text is empty or too large" }
    val document = PdfDocument()
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 11f
        color = android.graphics.Color.BLACK
    }
    val pageWidth = 595
    val pageHeight = 842
    val left = 42f
    val right = 42f
    val top = 54f
    val bottom = 48f
    val lineHeight = 17f
    val maxWidth = pageWidth - left - right
    val lines = mutableListOf<String>()
    text.replace("\r", "").split("\n").forEach { paragraph ->
        if (paragraph.isEmpty()) {
            lines += ""
        } else {
            var remaining = paragraph
            while (remaining.isNotEmpty()) {
                val count = paint.breakText(remaining, true, maxWidth, null).coerceAtLeast(1)
                var end = count
                if (count < remaining.length) {
                    val space = remaining.lastIndexOf(' ', count)
                    if (space > count / 2) end = space
                }
                lines += remaining.substring(0, end).trimEnd()
                remaining = remaining.substring(end).trimStart()
            }
        }
    }
    val linesPerPage = ((pageHeight - top - bottom) / lineHeight).toInt().coerceAtLeast(1)
    val pageChunks = lines.chunked(linesPerPage)
    pageChunks.forEachIndexed { index, chunk ->
        val info = PdfDocument.PageInfo.Builder(pageWidth, pageHeight, index + 1).create()
        val page = document.startPage(info)
        val canvas = page.canvas
        val heading = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = 14f
            isFakeBoldText = true
            color = android.graphics.Color.DKGRAY
        }
        canvas.drawText("GaGa translated document", left, 30f, heading)
        var y = top
        chunk.forEach { line ->
            if (line.isNotEmpty()) canvas.drawText(line, left, y, paint)
            y += lineHeight
        }
        document.finishPage(page)
    }
    val file = File.createTempFile("gaga-translated-", ".pdf", cacheDir)
    FileOutputStream(file).use { document.writeTo(it) }
    document.close()
    return file
}
