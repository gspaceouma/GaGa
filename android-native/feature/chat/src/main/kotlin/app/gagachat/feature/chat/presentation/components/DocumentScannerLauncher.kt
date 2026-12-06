package app.gagachat.feature.chat.presentation.components

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

/**
 * Launches Google's on-device multi-page scanner without requesting GaGa's
 * CAMERA permission. The caller owns the returned PDF URI and must copy it into
 * app-controlled storage before long-running background work or upload.
 */
@Composable
fun rememberDocumentScanner(
    onScanned: (pdfUri: Uri, pageCount: Int, pageImages: List<Uri>) -> Unit,
    onError: (String) -> Unit,
): () -> Unit {
    val context = LocalContext.current
    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.StartIntentSenderForResult(),
    ) { result ->
        if (result.resultCode == Activity.RESULT_CANCELED) return@rememberLauncherForActivityResult
        if (result.resultCode != Activity.RESULT_OK) {
            onError("The document scanner could not complete. Please try again.")
            return@rememberLauncherForActivityResult
        }
        val scan = GmsDocumentScanningResult.fromActivityResultIntent(result.data)
        val pdf = scan?.pdf
        if (pdf == null) {
            onError("No PDF was returned. Please scan the document again.")
            return@rememberLauncherForActivityResult
        }
        val pages = scan.pages.orEmpty().map { it.imageUri }
        onScanned(pdf.uri, pdf.pageCount, pages)
    }

    return remember(context, launcher, onScanned, onError) {
        {
            val activity = context.findActivity()
            if (activity == null) {
                onError("Document scanning is unavailable from this screen.")
            } else {
                val options = GmsDocumentScannerOptions.Builder()
                    .setGalleryImportAllowed(true)
                    .setPageLimit(50)
                    .setResultFormats(
                        GmsDocumentScannerOptions.RESULT_FORMAT_JPEG,
                        GmsDocumentScannerOptions.RESULT_FORMAT_PDF,
                    )
                    .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
                    .build()
                runCatching {
                    GmsDocumentScanning.getClient(options)
                        .getStartScanIntent(activity)
                        .addOnSuccessListener { intentSender ->
                            launcher.launch(IntentSenderRequest.Builder(intentSender).build())
                        }
                        .addOnFailureListener {
                            onError("Document scanning is not available on this device. Import a PDF or image instead.")
                        }
                }.onFailure {
                    onError("Document scanning could not start. Import a PDF or image instead.")
                }
            }
        }
    }
}
