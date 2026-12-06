package app.gagachat.feature.qr

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cameraswitch
import androidx.compose.material.icons.outlined.FlashlightOff
import androidx.compose.material.icons.outlined.FlashlightOn
import androidx.compose.material.icons.outlined.NoPhotography
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import app.gagachat.core.ui.component.GagaPrimaryButton
import app.gagachat.core.ui.component.GagaSecondaryButton
import app.gagachat.core.ui.theme.GagaDimens
import com.google.zxing.BarcodeFormat
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.PlanarYUVLuminanceSource
import com.google.zxing.common.HybridBinarizer
import java.util.concurrent.Executors
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean

/**
 * In-app QR scanner (Master Spec §C). Renders a CameraX preview and decodes QR
 * codes on-device with ZXing (pure-Java core, no ML Kit). Requests the CAMERA
 * permission at runtime and degrades gracefully: if the user denies the
 * permission or no camera is available, the caller's manual paste/type flow
 * still works.
 *
 * The preview includes a viewfinder frame, a torch toggle (when the lens has a
 * flash) and a front/back switch, so a code can be scanned in low light or from
 * a front-facing screen.
 *
 * [onCodeScanned] is invoked with the raw decoded text (e.g. `gaga://user/<id>`),
 * throttled so a single code is not reported dozens of times per second.
 */
@Composable
fun QrCameraScanner(
    onCodeScanned: (String) -> Unit,
    modifier: Modifier = Modifier,
    requestPermissionOnOpen: Boolean = false,
) {
    val context = LocalContext.current
    var hasPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var askedOnce by remember { mutableStateOf(false) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        askedOnce = true
        hasPermission = granted
    }

    // This is only enabled after an explicit Scan QR tap in the Chats header.
    // Avoid a second permission prompt when the user returns after denying.
    LaunchedEffect(requestPermissionOnOpen) {
        if (requestPermissionOnOpen && !hasPermission && !askedOnce) {
            askedOnce = true
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    if (hasPermission) {
        CameraPreview(onCodeScanned = onCodeScanned, modifier = modifier)
    } else {
        Column(
            modifier = modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(MaterialTheme.colorScheme.surfaceVariant)
                .padding(GagaDimens.space20),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.NoPhotography,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(40.dp),
            )
            Spacer(Modifier.height(GagaDimens.space12))
            Text(
                text = if (askedOnce) {
                    "Camera permission is off. Enable it to scan a QR code, or paste the code below."
                } else {
                    "Allow camera access to scan a GaGa QR code, or paste the code below."
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(GagaDimens.space16))
            GagaPrimaryButton(
                text = if (askedOnce) "Allow camera" else "Continue",
                onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
            )
            if (askedOnce) {
                Spacer(Modifier.height(GagaDimens.space8))
                GagaSecondaryButton(
                    text = "Open app settings",
                    onClick = { context.openAppSettings() },
                    leadingIcon = Icons.Outlined.Settings,
                )
            }
        }
    }
}

@Composable
private fun CameraPreview(
    onCodeScanned: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.COMPATIBLE
        }
    }
    val executor = remember { Executors.newSingleThreadExecutor() }
    val uiExecutor = remember(context) { ContextCompat.getMainExecutor(context) }
    val analyzer = remember(uiExecutor) { QrCodeAnalyzer(onCodeScanned, uiExecutor) }

    var useFrontCamera by remember { mutableStateOf(false) }
    var torchOn by remember { mutableStateOf(false) }
    var hasFlash by remember { mutableStateOf(false) }
    var camera by remember { mutableStateOf<Camera?>(null) }

    // The analysis executor lives for the whole composition, not per camera
    // binding, so flipping lenses does not shut down the analyzer thread.
    DisposableEffect(Unit) {
        onDispose { runCatching { executor.shutdown() } }
    }

    DisposableEffect(lifecycleOwner, useFrontCamera) {
        var disposed = false
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        cameraProviderFuture.addListener(
            {
                if (disposed) return@addListener
                runCatching {
                    val cameraProvider = cameraProviderFuture.get()
                    val preview = Preview.Builder().build().also {
                        it.setSurfaceProvider(previewView.surfaceProvider)
                    }
                    val analysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                        .also { it.setAnalyzer(executor, analyzer) }
                    val selector = if (useFrontCamera) {
                        CameraSelector.DEFAULT_FRONT_CAMERA
                    } else {
                        CameraSelector.DEFAULT_BACK_CAMERA
                    }
                    cameraProvider.unbindAll()
                    val bound = cameraProvider.bindToLifecycle(
                        lifecycleOwner,
                        selector,
                        preview,
                        analysis,
                    )
                    camera = bound
                    hasFlash = runCatching { bound.cameraInfo.hasFlashUnit() }.getOrDefault(false)
                    if (!hasFlash) torchOn = false
                }
            },
            ContextCompat.getMainExecutor(context),
        )
        onDispose {
            disposed = true
            runCatching {
                if (cameraProviderFuture.isDone) {
                    cameraProviderFuture.get().unbindAll()
                }
            }
            camera = null
        }
    }

    LaunchedEffect(torchOn, camera) {
        runCatching { camera?.cameraControl?.enableTorch(torchOn) }
    }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .aspectRatio(1f)
            .clip(RoundedCornerShape(16.dp))
            .background(Color.Black),
        contentAlignment = Alignment.Center,
    ) {
        AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
        ViewfinderFrame(Modifier.fillMaxSize())

        Row(
            modifier = Modifier.align(Alignment.TopEnd).padding(8.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (hasFlash) {
                IconButton(
                    onClick = { torchOn = !torchOn },
                    colors = IconButtonDefaults.iconButtonColors(
                        containerColor = Color.Black.copy(alpha = 0.45f),
                        contentColor = Color.White,
                    ),
                    modifier = Modifier.clip(CircleShape),
                ) {
                    Icon(
                        imageVector = if (torchOn) Icons.Outlined.FlashlightOff else Icons.Outlined.FlashlightOn,
                        contentDescription = if (torchOn) "Turn torch off" else "Turn torch on",
                    )
                }
            }
            IconButton(
                onClick = {
                    torchOn = false
                    useFrontCamera = !useFrontCamera
                },
                colors = IconButtonDefaults.iconButtonColors(
                    containerColor = Color.Black.copy(alpha = 0.45f),
                    contentColor = Color.White,
                ),
                modifier = Modifier.clip(CircleShape),
            ) {
                Icon(Icons.Outlined.Cameraswitch, contentDescription = "Switch camera")
            }
        }

        Text(
            text = "Align the QR code inside the frame",
            style = MaterialTheme.typography.labelMedium,
            color = Color.White,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .padding(bottom = 12.dp)
                .background(Color.Black.copy(alpha = 0.45f), RoundedCornerShape(50))
                .padding(horizontal = 12.dp, vertical = 6.dp),
        )
    }
}

/** Four corner brackets that frame the code without obscuring the preview. */
@Composable
private fun ViewfinderFrame(modifier: Modifier = Modifier) {
    androidx.compose.foundation.Canvas(modifier = modifier.padding(28.dp)) {
        val arm = minOf(size.width, size.height) * 0.16f
        val stroke = 4.dp.toPx()
        val color = Color.White.copy(alpha = 0.9f)
        val corners = listOf(
            Offset(0f, 0f) to Offset(1f, 1f),
            Offset(size.width, 0f) to Offset(-1f, 1f),
            Offset(0f, size.height) to Offset(1f, -1f),
            Offset(size.width, size.height) to Offset(-1f, -1f),
        )
        corners.forEach { (origin, direction) ->
            drawLine(
                color = color,
                start = origin,
                end = Offset(origin.x + arm * direction.x, origin.y),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
            drawLine(
                color = color,
                start = origin,
                end = Offset(origin.x, origin.y + arm * direction.y),
                strokeWidth = stroke,
                cap = StrokeCap.Round,
            )
        }
        // A faint inner guide so the user knows the target area.
        drawRect(
            color = Color.White.copy(alpha = 0.12f),
            topLeft = Offset(size.width * 0.12f, size.height * 0.12f),
            size = androidx.compose.ui.geometry.Size(size.width * 0.76f, size.height * 0.76f),
            style = Stroke(width = 1.dp.toPx()),
        )
    }
}

/** ZXing analyzer that decodes a QR code from each YUV frame, throttled. */
private class QrCodeAnalyzer(
    private val onCodeScanned: (String) -> Unit,
    private val mainExecutor: Executor,
) : ImageAnalysis.Analyzer {
    private val delivered = AtomicBoolean(false)

    private val reader = MultiFormatReader().apply {
        setHints(
            mapOf(
                DecodeHintType.POSSIBLE_FORMATS to listOf(BarcodeFormat.QR_CODE),
                DecodeHintType.TRY_HARDER to true,
                DecodeHintType.ALSO_INVERTED to true,
            ),
        )
    }

    @Volatile
    private var lastScanAt = 0L

    override fun analyze(image: ImageProxy) {
        try {
            val now = System.currentTimeMillis()
            if (delivered.get() || now - lastScanAt < 750L) return
            val bytes = image.toLuminanceBytes() ?: return
            val source = PlanarYUVLuminanceSource(
                bytes,
                image.width,
                image.height,
                0,
                0,
                image.width,
                image.height,
                false,
            )
            val bitmap = BinaryBitmap(HybridBinarizer(source))
            val text = reader.decodeWithState(bitmap).text
            if (!text.isNullOrBlank() && delivered.compareAndSet(false, true)) {
                lastScanAt = now
                // Analyzer runs on a camera executor. Route once on Android's
                // main executor so navigation/state are changed on the UI thread.
                mainExecutor.execute { onCodeScanned(text) }
            }
        } catch (_: NotFoundException) {
            // No QR in this frame; keep scanning.
        } catch (_: Exception) {
            // Defensive: never crash the camera thread on a bad frame.
        } finally {
            reader.reset()
            image.close()
        }
    }
}

/** Opens this app's system settings page so a denied permission can be fixed. */
private fun Context.openAppSettings() {
    runCatching {
        startActivity(
            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
                data = Uri.fromParts("package", packageName, null)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            },
        )
    }
}

/**
 * Copies the Y (luminance) plane of [this] frame into a tightly-packed
 * `width * height` byte array, honouring `rowStride`/`pixelStride` padding that
 * some devices add.
 */
private fun ImageProxy.toLuminanceBytes(): ByteArray? {
    val plane = planes.firstOrNull() ?: return null
    val buffer = plane.buffer
    val rowStride = plane.rowStride
    val pixelStride = plane.pixelStride
    val w = width
    val h = height
    if (w <= 0 || h <= 0 || rowStride <= 0 || pixelStride <= 0) return null

    if (pixelStride == 1 && rowStride == w) {
        val bytes = ByteArray(buffer.remaining())
        buffer.get(bytes)
        return bytes
    }

    val out = ByteArray(w * h)
    val row = ByteArray(rowStride)
    var offset = 0
    for (y in 0 until h) {
        if (offset >= buffer.limit()) break
        val toRead = minOf(rowStride, buffer.limit() - offset)
        buffer.position(offset)
        buffer.get(row, 0, toRead)
        var i = 0
        var x = 0
        while (x < w && i < toRead) {
            out[y * w + x] = row[i]
            x++
            i += pixelStride
        }
        offset += rowStride
    }
    return out
}
