package com.soullink.android.ui.components

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.rounded.FlashOff
import androidx.compose.material.icons.rounded.FlashOn
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.soullink_core.SoulLinkEngine
import java.util.concurrent.Executors

/**
 * Tách username/handle từ mã QR của DoffZuck (`soullink://user/<username>` hoặc URL chia sẻ).
 * Trả về `null` nếu mã QR không thuộc định dạng hồ sơ DoffZuck.
 */
fun extractDoffZuckUserHandleFromQr(raw: String): String? {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return null

    val lower = trimmed.lowercase()
    if (lower.startsWith("soullink://user/") || lower.startsWith("soullink://profile/")) {
        val afterScheme = trimmed.substringAfter("://").substringAfter("/")
        val clean = afterScheme.substringBefore("?").substringBefore("#").trim().trimStart('@')
        return clean.takeIf { it.isNotEmpty() && !it.contains('/') }
    }

    if (lower.startsWith("https://") || lower.startsWith("http://")) {
        val uri = runCatching { Uri.parse(trimmed) }.getOrNull() ?: return null
        val host = uri.host?.lowercase().orEmpty()
        val isDoffZuckHost = host.contains("duanlqd.tech") || host.contains("soullink") || host.contains("doffzuck")
        if (!isDoffZuckHost) return null
        val segments = uri.pathSegments.filter { it.isNotBlank() }
        if (segments.size >= 2 && (segments[0].equals("user", ignoreCase = true) || segments[0].equals("u", ignoreCase = true))) {
            return segments[1].trim().trimStart('@').takeIf { it.isNotEmpty() }
        }
    }

    return null
}

/**
 * Màn hình quét mã QR tìm bạn toàn màn hình (Pure OLED Dark Mode),
 * dùng CameraX + ML Kit Barcode Scanning + chọn ảnh QR từ thư viện.
 */
@Composable
fun QrScannerDialog(
    engine: SoulLinkEngine,
    onDismiss: () -> Unit,
    onUserResolved: (userId: String) -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted
    }

    var torchEnabled by remember { mutableStateOf(false) }
    var hasFlashUnit by remember { mutableStateOf(false) }
    var cameraRef by remember { mutableStateOf<Camera?>(null) }
    var isProcessingScan by remember { mutableStateOf(false) }
    var statusNotice by remember { mutableStateOf<String?>(null) }
    var scanCooldownActive by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    LaunchedEffect(statusNotice) {
        if (statusNotice != null) {
            delay(2200)
            statusNotice = null
            scanCooldownActive = false
        }
    }

    fun handleScannedQrValue(rawValue: String) {
        if (isProcessingScan || scanCooldownActive) return
        val handle = extractDoffZuckUserHandleFromQr(rawValue)
        if (handle == null) {
            scanCooldownActive = true
            haptics.onPinUnlockError()
            statusNotice = "Mã QR không hợp lệ"
            return
        }

        isProcessingScan = true
        statusNotice = null
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                runCatching { engine.fetchProfileByLinkOrQr(handle) }
            }
            isProcessingScan = false
            res.onSuccess { user ->
                haptics.onPinUnlockSuccess()
                onUserResolved(user.id)
            }.onFailure {
                scanCooldownActive = true
                haptics.onPinUnlockError()
                statusNotice = "Không tìm thấy người dùng @$handle"
            }
        }
    }

    val pickImageLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            isProcessingScan = true
            val scannedText = withContext(Dispatchers.IO) {
                runCatching {
                    val image = InputImage.fromFilePath(context, uri)
                    val options = BarcodeScannerOptions.Builder()
                        .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                        .build()
                    val scanner = BarcodeScanning.getClient(options)
                    val task = scanner.process(image)
                    com.google.android.gms.tasks.Tasks.await(task)
                        .firstOrNull { !it.rawValue.isNullOrBlank() }
                        ?.rawValue
                }.getOrNull()
            }
            isProcessingScan = false
            if (scannedText.isNullOrBlank()) {
                scanCooldownActive = true
                haptics.onPinUnlockError()
                statusNotice = "Không tìm thấy mã QR trong ảnh"
            } else {
                handleScannedQrValue(scannedText)
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!isProcessingScan) onDismiss() },
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        BackHandler(enabled = !isProcessingScan) {
            onDismiss()
        }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            if (hasCameraPermission) {
                QrCameraPreviewBox(
                    lifecycleOwner = lifecycleOwner,
                    onCameraReady = { cam ->
                        cameraRef = cam
                        hasFlashUnit = cam.cameraInfo.hasFlashUnit()
                    },
                    onQrDetected = { raw ->
                        handleScannedQrValue(raw)
                    },
                )

                // Khung ngắm vuông bo góc tối giản
                QrScannerViewfinderOverlay(
                    modifier = Modifier.fillMaxSize(),
                )
            } else {
                Column(
                    modifier = Modifier
                        .align(Alignment.Center)
                        .padding(horizontal = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(14.dp),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.QrCodeScanner,
                        contentDescription = null,
                        tint = Color(0xFF7C6BFF),
                        modifier = Modifier.size(56.dp),
                    )
                    Text(
                        text = "Cần quyền Camera để quét mã QR kết bạn",
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        textAlign = TextAlign.Center,
                    )
                    Button(
                        onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF7C6BFF)),
                    ) {
                        Text("Cấp quyền Camera", color = Color.White)
                    }
                }
            }

            // Thanh tiêu đề trên cùng
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp)
                    .align(Alignment.TopCenter),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Surface(
                    color = Color.Black.copy(alpha = 0.65f),
                    shape = CircleShape,
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                ) {
                    IconButton(
                        onClick = { if (!isProcessingScan) onDismiss() },
                        enabled = !isProcessingScan,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Đóng",
                            tint = Color.White,
                        )
                    }
                }

                Surface(
                    color = Color.Black.copy(alpha = 0.65f),
                    shape = RoundedCornerShape(20.dp),
                    border = BorderStroke(1.dp, Color.White.copy(alpha = 0.14f)),
                ) {
                    Text(
                        text = "Quét mã QR DoffZuck",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = Color.White,
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    )
                }

                Spacer(modifier = Modifier.size(48.dp))
            }

            // Thông báo lỗi / trạng thái đang xử lý ở phía dưới khung ngắm
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 24.dp, vertical = 28.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(18.dp),
            ) {
                if (isProcessingScan) {
                    Surface(
                        color = Color(0xFF141419),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.15f)),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                                color = Color(0xFF7C6BFF),
                            )
                            Text(
                                text = "Đang tìm hồ sơ...",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White,
                            )
                        }
                    }
                } else if (statusNotice != null) {
                    Surface(
                        color = Color(0xFF2B1215),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, Color(0xFFFF6B6B).copy(alpha = 0.5f)),
                    ) {
                        Text(
                            text = statusNotice.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            fontWeight = FontWeight.Medium,
                            color = Color(0xFFFF8A8A),
                            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                        )
                    }
                } else {
                    Text(
                        text = "Đưa mã QR trang cá nhân DoffZuck vào khung ngắm",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color.White.copy(alpha = 0.85f),
                        textAlign = TextAlign.Center,
                    )
                }

                // Nút Đèn flash & Chọn ảnh QR từ thư viện
                Row(
                    horizontalArrangement = Arrangement.spacedBy(20.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (hasCameraPermission && hasFlashUnit) {
                        QrActionPillButton(
                            icon = if (torchEnabled) Icons.Rounded.FlashOn else Icons.Rounded.FlashOff,
                            label = if (torchEnabled) "Tắt đèn" else "Đèn flash",
                            active = torchEnabled,
                            onClick = {
                                haptics.onSegmentTick()
                                val next = !torchEnabled
                                torchEnabled = next
                                cameraRef?.cameraControl?.enableTorch(next)
                            },
                        )
                    }

                    QrActionPillButton(
                        icon = Icons.Rounded.PhotoLibrary,
                        label = "Chọn ảnh QR",
                        active = false,
                        onClick = {
                            haptics.onSegmentTick()
                            pickImageLauncher.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                            )
                        },
                    )
                }
            }
        }
    }
}

@Composable
private fun QrActionPillButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    label: String,
    active: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        onClick = onClick,
        color = if (active) Color(0xFF7C6BFF).copy(alpha = 0.28f) else Color(0xFF141419).copy(alpha = 0.88f),
        shape = RoundedCornerShape(24.dp),
        border = BorderStroke(
            width = 1.dp,
            color = if (active) Color(0xFF7C6BFF) else Color.White.copy(alpha = 0.18f),
        ),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = label,
                tint = Color.White,
                modifier = Modifier.size(18.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                fontWeight = FontWeight.Medium,
                color = Color.White,
            )
        }
    }
}

@Composable
private fun QrScannerViewfinderOverlay(
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        val boxSize = (size.minDimension * 0.66f).coerceIn(220.dp.toPx(), 300.dp.toPx())
        val left = (size.width - boxSize) / 2f
        val top = (size.height - boxSize) / 2f - 28.dp.toPx()
        val rect = Rect(left, top, left + boxSize, top + boxSize)
        val radius = 22.dp.toPx()

        val cutoutPath = Path().apply {
            addRoundRect(RoundRect(rect, CornerRadius(radius, radius)))
        }
        clipPath(cutoutPath, clipOp = ClipOp.Difference) {
            drawRect(color = Color.Black.copy(alpha = 0.65f))
        }

        val strokeWidth = 3.dp.toPx()
        val bracketLen = 28.dp.toPx()
        val accent = Color(0xFF7C6BFF)

        drawRoundRect(
            color = Color.White.copy(alpha = 0.22f),
            topLeft = Offset(left, top),
            size = androidx.compose.ui.geometry.Size(boxSize, boxSize),
            cornerRadius = CornerRadius(radius, radius),
            style = Stroke(width = 1.dp.toPx()),
        )

        // 4 góc khung ngắm
        val corners = listOf(
            // Top-left
            Pair(Offset(left, top + bracketLen), Offset(left, top)) to Offset(left + bracketLen, top),
            // Top-right
            Pair(Offset(left + boxSize - bracketLen, top), Offset(left + boxSize, top)) to Offset(left + boxSize, top + bracketLen),
            // Bottom-left
            Pair(Offset(left, top + boxSize - bracketLen), Offset(left, top + boxSize)) to Offset(left + bracketLen, top + boxSize),
            // Bottom-right
            Pair(Offset(left + boxSize - bracketLen, top + boxSize), Offset(left + boxSize, top + boxSize)) to Offset(left + boxSize, top + boxSize - bracketLen),
        )
        corners.forEach { (seg1, end) ->
            drawLine(accent, seg1.first, seg1.second, strokeWidth = strokeWidth, cap = StrokeCap.Round)
            drawLine(accent, seg1.second, end, strokeWidth = strokeWidth, cap = StrokeCap.Round)
        }
    }
}

@androidx.annotation.OptIn(androidx.camera.core.ExperimentalGetImage::class)
@Composable
private fun QrCameraPreviewBox(
    lifecycleOwner: androidx.lifecycle.LifecycleOwner,
    onCameraReady: (Camera) -> Unit,
    onQrDetected: (String) -> Unit,
) {
    val context = LocalContext.current
    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val barcodeScanner = remember {
        val options = BarcodeScannerOptions.Builder()
            .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
            .build()
        BarcodeScanning.getClient(options)
    }

    DisposableEffect(Unit) {
        onDispose {
            runCatching { barcodeScanner.close() }
            runCatching { analysisExecutor.shutdown() }
        }
    }

    AndroidView(
        modifier = Modifier.fillMaxSize(),
        factory = { ctx ->
            val previewView = PreviewView(ctx).apply {
                scaleType = PreviewView.ScaleType.FILL_CENTER
            }
            val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
            cameraProviderFuture.addListener(
                {
                    val cameraProvider = runCatching { cameraProviderFuture.get() }.getOrNull()
                        ?: return@addListener
                    val preview = Preview.Builder().build().apply {
                        surfaceProvider = previewView.surfaceProvider
                    }
                    val imageAnalysis = ImageAnalysis.Builder()
                        .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                        .build()
                    imageAnalysis.setAnalyzer(analysisExecutor) { imageProxy ->
                        val mediaImage = imageProxy.image
                        if (mediaImage == null) {
                            imageProxy.close()
                            return@setAnalyzer
                        }
                        val inputImage = InputImage.fromMediaImage(
                            mediaImage,
                            imageProxy.imageInfo.rotationDegrees,
                        )
                        barcodeScanner.process(inputImage)
                            .addOnSuccessListener { barcodes ->
                                val raw = barcodes.firstOrNull { !it.rawValue.isNullOrBlank() }?.rawValue
                                if (raw != null) {
                                    onQrDetected(raw)
                                }
                            }
                            .addOnCompleteListener {
                                imageProxy.close()
                            }
                    }

                    runCatching {
                        cameraProvider.unbindAll()
                        val camera = cameraProvider.bindToLifecycle(
                            lifecycleOwner,
                            CameraSelector.DEFAULT_BACK_CAMERA,
                            preview,
                            imageAnalysis,
                        )
                        onCameraReady(camera)
                    }
                },
                ContextCompat.getMainExecutor(ctx),
            )
            previewView
        },
    )
}
