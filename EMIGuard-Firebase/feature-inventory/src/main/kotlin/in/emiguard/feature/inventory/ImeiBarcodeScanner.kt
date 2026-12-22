package `in`.emiguard.feature.inventory

import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.common.util.concurrent.ListenableFuture
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import `in`.emiguard.core.common.ImeiValidator
import `in`.emiguard.core.designsystem.theme.EmiGuardSpacing
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * Production CameraX + ML Kit 1D barcode scanner dedicated to retail smartphone
 * box IMEI labels (`CODE_128`, `EAN_13`, `CODE_39`, `ITF`, `UPC_A`).
 *
 * - Requests runtime CAMERA permission explicitly with immediate manual fallback.
 * - Includes a torch toggle for glossy or low-light retail packaging labels.
 * - Validates extracted 15-digit IMEIs with [ImeiValidator.extractImeiFromBarcode]
 *   and debounces repeated frames.
 */
@OptIn(ExperimentalGetImage::class)
@Composable
fun ImeiBarcodeScannerCard(
    targetLabel: String,
    onImeiScanned: (imei: String, luhnValid: Boolean) -> Unit,
    onClose: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    var scanFeedback by remember(targetLabel) {
        mutableStateOf("Align the $targetLabel barcode inside the wide guide box.")
    }
    var isErrorFeedback by remember { mutableStateOf(false) }
    var torchEnabled by remember { mutableStateOf(false) }
    var activeCamera by remember { mutableStateOf<Camera?>(null) }
    var lastRawValue by remember { mutableStateOf<String?>(null) }
    var lastAcceptedElapsedMs by remember { mutableLongStateOf(0L) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (!granted) {
            scanFeedback = "Camera permission is required to scan barcodes. Enter the 15-digit IMEI manually."
            isErrorFeedback = true
        }
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(EmiGuardSpacing.Sm),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        if (!hasCameraPermission) {
            Text(
                text = "Camera Access Needed",
                style = MaterialTheme.typography.titleSmall
            )
            Text(
                text = "Allow camera access to scan the box IMEI barcode, or type the 15 digits manually.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                    Text("Allow Camera")
                }
                OutlinedButton(onClick = onClose) {
                    Text("Manual Entry")
                }
            }
        } else {
            val previewView = remember {
                PreviewView(context).apply {
                    layoutParams = ViewGroup.LayoutParams(
                        ViewGroup.LayoutParams.MATCH_PARENT,
                        ViewGroup.LayoutParams.MATCH_PARENT
                    )
                    scaleType = PreviewView.ScaleType.FILL_CENTER
                }
            }
            val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
            val barcodeScanner = remember {
                val options = BarcodeScannerOptions.Builder()
                    .setBarcodeFormats(
                        Barcode.FORMAT_CODE_128,
                        Barcode.FORMAT_EAN_13,
                        Barcode.FORMAT_CODE_39,
                        Barcode.FORMAT_ITF,
                        Barcode.FORMAT_UPC_A
                    )
                    .build()
                BarcodeScanning.getClient(options)
            }

            DisposableEffect(lifecycleOwner, previewView) {
                val cameraProviderFuture: ListenableFuture<ProcessCameraProvider> =
                    ProcessCameraProvider.getInstance(context)
                val mainExecutor: Executor = ContextCompat.getMainExecutor(context)
                var boundCameraProvider: ProcessCameraProvider? = null
                var isDisposed = false

                val listener = Runnable {
                    if (isDisposed) return@Runnable
                    runCatching {
                        val cameraProvider: ProcessCameraProvider = cameraProviderFuture.get()
                        if (isDisposed) return@runCatching
                        boundCameraProvider = cameraProvider
                        val preview = Preview.Builder().build().also {
                            it.setSurfaceProvider(previewView.surfaceProvider)
                        }
                        val analysis = ImageAnalysis.Builder()
                            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                            .build()
                            .also { imageAnalysis ->
                                imageAnalysis.setAnalyzer(analysisExecutor) { imageProxy ->
                                    val mediaImage = imageProxy.image
                                    if (mediaImage == null) {
                                        imageProxy.close()
                                        return@setAnalyzer
                                    }
                                    val inputImage = InputImage.fromMediaImage(
                                        mediaImage,
                                        imageProxy.imageInfo.rotationDegrees
                                    )
                                    barcodeScanner.process(inputImage)
                                        .addOnSuccessListener { barcodes ->
                                            val raw = barcodes.firstNotNullOfOrNull { bc ->
                                                bc.rawValue?.trim()?.takeIf { it.isNotEmpty() }
                                            } ?: return@addOnSuccessListener
                                            val nowMs = SystemClock.elapsedRealtime()
                                            if (raw == lastRawValue && (nowMs - lastAcceptedElapsedMs) < 2000L) {
                                                return@addOnSuccessListener
                                            }
                                            lastRawValue = raw
                                            lastAcceptedElapsedMs = nowMs

                                            val imei = ImeiValidator.extractImeiFromBarcode(raw)
                                            if (imei == null) {
                                                isErrorFeedback = true
                                                scanFeedback = "Barcode read, but no 15-digit IMEI found. Try the IMEI barcode strip."
                                            } else {
                                                val luhnOk = ImeiValidator.isValidLuhn(imei)
                                                isErrorFeedback = !luhnOk
                                                scanFeedback = if (luhnOk) {
                                                    "Captured $targetLabel: $imei (Luhn verified)"
                                                } else {
                                                    "Captured 15 digits ($imei) — verify check digit against box label."
                                                }
                                                onImeiScanned(imei, luhnOk)
                                            }
                                        }
                                        .addOnFailureListener {
                                            isErrorFeedback = true
                                            scanFeedback = "Unable to read barcode frame. Hold steady or turn on torch."
                                        }
                                        .addOnCompleteListener {
                                            imageProxy.close()
                                        }
                                }
                            }

                        cameraProvider.unbindAll()
                        activeCamera = cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            analysis
                        )
                    }.onFailure { err ->
                        isErrorFeedback = true
                        scanFeedback = err.message ?: "Camera unavailable. Enter the 15-digit IMEI manually."
                    }
                }
                cameraProviderFuture.addListener(listener, mainExecutor)

                onDispose {
                    isDisposed = true
                    runCatching { activeCamera?.cameraControl?.enableTorch(false) }
                    activeCamera = null
                    runCatching { boundCameraProvider?.unbindAll() }
                    runCatching { barcodeScanner.close() }
                    analysisExecutor.shutdown()
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                AndroidView(
                    factory = { previewView },
                    modifier = Modifier.matchParentSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.86f)
                        .height(58.dp)
                        .border(
                            width = 2.dp,
                            color = if (isErrorFeedback) MaterialTheme.colorScheme.error else Color.White,
                            shape = RoundedCornerShape(8.dp)
                        )
                )
            }

            Text(
                text = scanFeedback,
                style = MaterialTheme.typography.labelSmall,
                color = if (isErrorFeedback) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                val hasFlash = activeCamera?.cameraInfo?.hasFlashUnit() == true
                if (hasFlash) {
                    OutlinedButton(
                        onClick = {
                            val next = !torchEnabled
                            torchEnabled = next
                            runCatching { activeCamera?.cameraControl?.enableTorch(next) }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(if (torchEnabled) "Torch Off" else "Torch On")
                    }
                }
                OutlinedButton(
                    onClick = onClose,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("Close Scanner")
                }
            }
        }
    }
}
