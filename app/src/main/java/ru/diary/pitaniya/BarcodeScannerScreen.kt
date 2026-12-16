package ru.diary.pitaniya

import android.view.Surface
import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.FlashOff
import androidx.compose.material.icons.filled.FlashOn
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScanner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import java.util.concurrent.ExecutorService
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@Composable
internal fun BarcodeScannerScreen(
    colors: DiaryColors,
    hasCameraPermission: Boolean,
    onBarcodeDetected: (String) -> Unit,
    onClose: () -> Unit,
    onManualEntry: () -> Unit,
) {
    BackHandler(onBack = onClose)
    var cameraError by remember { mutableStateOf<String?>(null) }
    var cameraReady by remember { mutableStateOf(false) }
    var hasFlash by remember { mutableStateOf(false) }
    var torchEnabled by remember { mutableStateOf(false) }
    var cameraSession by remember { mutableStateOf(0) }

    fun retryCamera() {
        cameraError = null
        cameraReady = false
        cameraSession++
    }

    Column(
        modifier = Modifier.fillMaxSize().background(Color(0xFF211B20)),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(onClick = onClose) {
                Icon(Icons.Filled.Close, contentDescription = "Закрыть сканер", tint = Color.White)
            }
            Text(
                "Сканирование",
                modifier = Modifier.weight(1f),
                color = Color.White,
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
            )
            if (hasCameraPermission && cameraReady && hasFlash) {
                IconButton(onClick = { torchEnabled = !torchEnabled }) {
                    Icon(
                        if (torchEnabled) Icons.Filled.FlashOn else Icons.Filled.FlashOff,
                        contentDescription = if (torchEnabled) "Выключить фонарик" else "Включить фонарик",
                        tint = if (torchEnabled) colors.softPink else Color.White,
                    )
                }
            } else {
                Spacer(Modifier.size(48.dp))
            }
        }

        Text(
            "Наведите камеру на штрихкод",
            color = Color.White,
            fontSize = 16.sp,
            fontWeight = FontWeight.Medium,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )

        Box(
            modifier = Modifier.weight(1f).fillMaxWidth().padding(horizontal = 12.dp),
            contentAlignment = Alignment.Center,
        ) {
            when {
                !hasCameraPermission -> ScannerMessage(
                    text = "Для сканирования разрешите доступ к камере или введите штрихкод вручную.",
                    colors = colors,
                )
                cameraError != null -> ScannerMessage(text = cameraError.orEmpty(), colors = colors)
                else -> {
                    key(cameraSession) {
                        BarcodeCameraPreview(
                            modifier = Modifier.fillMaxSize(),
                            torchEnabled = torchEnabled,
                            onReady = { available ->
                                cameraReady = true
                                hasFlash = available
                                cameraError = null
                            },
                            onError = {
                                cameraReady = false
                                cameraError = it
                            },
                            onBarcodeDetected = onBarcodeDetected,
                        )
                    }
                    Box(
                        Modifier
                            .fillMaxWidth(0.84f)
                            .heightIn(min = 115.dp, max = 180.dp)
                            .border(2.dp, colors.softPink, RoundedCornerShape(22.dp)),
                    )
                    if (!cameraReady) {
                        CircularProgressIndicator(
                            color = colors.softPink,
                            modifier = Modifier.align(Alignment.Center).size(34.dp),
                        )
                    }
                }
            }
        }

        Column(
            modifier = Modifier.fillMaxWidth().background(Color(0xFF2E262C)).padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(9.dp),
        ) {
            if (cameraError != null) {
                Button(
                    onClick = ::retryCamera,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = colors.primary),
                ) {
                    Text("Повторить запуск камеры")
                }
            }
            Button(
                onClick = onManualEntry,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = colors.softPink,
                    contentColor = colors.text,
                ),
            ) {
                Icon(Icons.Filled.Keyboard, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(7.dp))
                Text("Ввести код вручную")
            }
        }
    }
}

@Composable
private fun ScannerMessage(text: String, colors: DiaryColors) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Text(text, color = Color.White, fontSize = 15.sp)
        Text("Код можно найти в каталоге, введя его вручную.", color = colors.softPink, fontSize = 13.sp)
    }
}

@Composable
@androidx.annotation.OptIn(markerClass = [ExperimentalGetImage::class])
private fun BarcodeCameraPreview(
    modifier: Modifier,
    torchEnabled: Boolean,
    onReady: (Boolean) -> Unit,
    onError: (String) -> Unit,
    onBarcodeDetected: (String) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember(context) {
        PreviewView(context).apply {
            scaleType = PreviewView.ScaleType.FILL_CENTER
            implementationMode = PreviewView.ImplementationMode.PERFORMANCE
        }
    }
    val currentOnReady by rememberUpdatedState(onReady)
    val currentOnError by rememberUpdatedState(onError)
    val currentOnBarcodeDetected by rememberUpdatedState(onBarcodeDetected)
    val camera = remember { mutableStateOf<Camera?>(null) }
    val mainExecutor = remember(context) { ContextCompat.getMainExecutor(context) }

    DisposableEffect(context, lifecycleOwner, previewView) {
        val cameraExecutor: ExecutorService = Executors.newSingleThreadExecutor()
        val scanner = createBarcodeScanner()
        val cameraProviderFuture = ProcessCameraProvider.getInstance(context)
        val preview = Preview.Builder().build()
        val analysis = ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .setTargetRotation(previewView.display?.rotation ?: Surface.ROTATION_0)
            .build()
        val disposed = AtomicBoolean(false)
        var boundProvider: ProcessCameraProvider? = null

        analysis.setAnalyzer(cameraExecutor) { imageProxy ->
            val mediaImage = imageProxy.image
            if (disposed.get() || mediaImage == null) {
                imageProxy.close()
            } else {
                val image = InputImage.fromMediaImage(mediaImage, imageProxy.imageInfo.rotationDegrees)
                scanner.process(image)
                    .addOnSuccessListener(mainExecutor) { barcodes ->
                        if (!disposed.get()) {
                            val value = barcodes.firstNotNullOfOrNull { barcode ->
                                barcode.rawValue?.takeIf { barcode.format in FOOD_BARCODE_FORMATS }
                            }
                            if (value != null) currentOnBarcodeDetected(value)
                        }
                    }
                    .addOnFailureListener(mainExecutor) {
                        if (!disposed.get()) {
                            currentOnError("Не удалось распознать штрихкод. Попробуйте ещё раз.")
                        }
                    }
                    .addOnCompleteListener { imageProxy.close() }
            }
        }

        cameraProviderFuture.addListener(
            {
                if (!disposed.get()) {
                    try {
                        val provider = cameraProviderFuture.get()
                        boundProvider = provider
                        preview.setSurfaceProvider(previewView.surfaceProvider)
                        val boundCamera = provider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            analysis,
                        )
                        camera.value = boundCamera
                        currentOnReady(boundCamera.cameraInfo.hasFlashUnit())
                    } catch (error: Exception) {
                        currentOnError(error.message?.let { "Не удалось запустить камеру: $it" }
                            ?: "Не удалось запустить камеру.")
                    }
                }
            },
            mainExecutor,
        )

        onDispose {
            disposed.set(true)
            analysis.clearAnalyzer()
            camera.value = null
            boundProvider?.unbind(preview, analysis)
            cameraExecutor.shutdown()
            scanner.close()
        }
    }

    LaunchedEffect(camera.value, torchEnabled) {
        camera.value?.cameraControl?.enableTorch(torchEnabled)
    }

    AndroidView(factory = { previewView }, modifier = modifier)
}

private fun createBarcodeScanner(): BarcodeScanner {
    val options = BarcodeScannerOptions.Builder()
        .setBarcodeFormats(
            Barcode.FORMAT_EAN_13,
            Barcode.FORMAT_EAN_8,
            Barcode.FORMAT_UPC_A,
            Barcode.FORMAT_UPC_E,
            Barcode.FORMAT_CODE_128,
            Barcode.FORMAT_CODE_39,
            Barcode.FORMAT_ITF,
        )
        .build()
    return BarcodeScanning.getClient(options)
}

private val FOOD_BARCODE_FORMATS = setOf(
    Barcode.FORMAT_EAN_13,
    Barcode.FORMAT_EAN_8,
    Barcode.FORMAT_UPC_A,
    Barcode.FORMAT_UPC_E,
    Barcode.FORMAT_CODE_128,
    Barcode.FORMAT_CODE_39,
    Barcode.FORMAT_ITF,
)
