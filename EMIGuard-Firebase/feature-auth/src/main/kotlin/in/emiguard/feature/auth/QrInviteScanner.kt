package `in`.emiguard.feature.auth

import android.Manifest
import android.content.pm.PackageManager
import android.os.SystemClock
import android.view.ViewGroup
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.Spacer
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
import `in`.emiguard.core.designsystem.theme.EmiGuardSpacing
import `in`.emiguard.core.security.QrInviteParser
import java.util.concurrent.Executor
import java.util.concurrent.Executors

/**
 * Production CameraX + ML Kit QR scanner dedicated strictly to EMIGuard customer
 * account-linking invitations (`emiguard://invite?org=...&code=EG-...`).
 *
 * Security invariants:
 * - Requests runtime CAMERA permission explicitly with clear manual fallback.
 * - Rejects MDM/Android Enterprise provisioning payloads and embedded PII via [QrInviteParser].
 * - Debounces duplicate scans so a single frame burst cannot submit repeated redemptions.
 * - Never auto-redeems without authenticated sign-in and explicit agreement/privacy consent.
 */
@OptIn(ExperimentalGetImage::class)
@Composable
fun QrInviteScannerCard(
    onInviteScanned: (QrInviteParser.ParsedInvite) -> Unit,
    onManualFallback: () -> Unit,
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
    var scanFeedback by remember { mutableStateOf("Align the shop invitation QR code inside the frame.") }
    var isErrorFeedback by remember { mutableStateOf(false) }
    var lastRawValue by remember { mutableStateOf<String?>(null) }
    var lastAcceptedElapsedMs by remember { mutableLongStateOf(0L) }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
        if (!granted) {
            scanFeedback = "Camera permission is required to scan QR codes. You can enter the code manually below."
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
            .clip(RoundedCornerShape(16.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .padding(EmiGuardSpacing.Md),
        verticalArrangement = Arrangement.spacedBy(EmiGuardSpacing.Sm)
    ) {
        if (!hasCameraPermission) {
            Text(
                text = "Camera Access Needed",
                style = MaterialTheme.typography.titleMedium
            )
            Text(
                text = "Grant camera permission to scan your EMIGuard linking QR, or enter the invite code manually.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) }) {
                    Text("Allow Camera")
                }
                OutlinedButton(onClick = onManualFallback) {
                    Text("Enter Manually")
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
                    .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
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
                                            val raw = barcodes.firstOrNull { !it.rawValue.isNullOrBlank() }
                                                ?.rawValue
                                                ?.trim()
                                                ?: return@addOnSuccessListener
                                            val nowMs = SystemClock.elapsedRealtime()
                                            // Prevent duplicate callback storms for the same QR frame
                                            if (raw == lastRawValue && (nowMs - lastAcceptedElapsedMs) < 2500L) {
                                                return@addOnSuccessListener
                                            }
                                            lastRawValue = raw
                                            lastAcceptedElapsedMs = nowMs

                                            val parsed = QrInviteParser.parse(raw)
                                            if (parsed == null) {
                                                isErrorFeedback = true
                                                scanFeedback = "Rejected invalid or unsupported QR code. Only EMIGuard customer invite QRs are accepted."
                                            } else {
                                                isErrorFeedback = false
                                                scanFeedback = "Invite verified for ${parsed.organizationId}."
                                                onInviteScanned(parsed)
                                            }
                                        }
                                        .addOnFailureListener {
                                            isErrorFeedback = true
                                            scanFeedback = "Unable to read QR frame. Try holding steady in good light."
                                        }
                                        .addOnCompleteListener {
                                            imageProxy.close()
                                        }
                                }
                            }

                        cameraProvider.unbindAll()
                        cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            analysis
                        )
                    }.onFailure { err ->
                        isErrorFeedback = true
                        scanFeedback = err.message ?: "Camera unavailable. Please enter the invite code manually."
                    }
                }
                cameraProviderFuture.addListener(listener, mainExecutor)

                onDispose {
                    isDisposed = true
                    runCatching { boundCameraProvider?.unbindAll() }
                    runCatching { barcodeScanner.close() }
                    analysisExecutor.shutdown()
                }
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                AndroidView(
                    factory = { previewView },
                    modifier = Modifier.matchParentSize()
                )
                Box(
                    modifier = Modifier
                        .fillMaxWidth(0.62f)
                        .height(140.dp)
                        .border(
                            width = 2.dp,
                            color = if (isErrorFeedback) MaterialTheme.colorScheme.error else Color.White,
                            shape = RoundedCornerShape(12.dp)
                        )
                )
            }

            Text(
                text = scanFeedback,
                style = MaterialTheme.typography.labelLarge,
                color = if (isErrorFeedback) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(modifier = Modifier.height(2.dp))
            OutlinedButton(
                onClick = onManualFallback,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Close Scanner & Enter Code Manually")
            }
        }
    }
}
