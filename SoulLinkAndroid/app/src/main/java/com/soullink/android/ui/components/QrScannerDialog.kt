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
import androidx.compose.ui.draw.drawWithCache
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
        val isDoffZuckHost = host == "duanlqd.tech" || host.endsWith(".duanlqd.tech")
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
                    try {
                        val task = scanner.process(image)
                        com.google.android.gms.tasks.Tasks.await(task)
                            .firstOrNull { !it.rawValue.isNullOrBlank() }
                            ?.rawValue
                    } finally {
                        runCatching { scanner.close() }
                    }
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
                SharedQrScannerView(
                    modifier = Modifier.fillMaxSize(),
                    isPaused = isProcessingScan || scanCooldownActive,
                    oneShot = false,
                    viewfinderSize = null,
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
                        text = "Quét mã QR Meyin",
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
                            MeyinLoadingIndicator(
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
                        text = "Đưa mã QR trang cá nhân Meyin vào khung ngắm",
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
    Spacer(
        modifier = modifier.drawWithCache {
            val boxSize = (size.minDimension * 0.66f).coerceIn(220.dp.toPx(), 300.dp.toPx())
            val left = (size.width - boxSize) / 2f
            val top = (size.height - boxSize) / 2f - 28.dp.toPx()
            val rect = Rect(left, top, left + boxSize, top + boxSize)
            val radius = 22.dp.toPx()
            val cornerRadius = CornerRadius(radius, radius)
            val rectSize = androidx.compose.ui.geometry.Size(boxSize, boxSize)
            val rectTopLeft = Offset(left, top)

            val cutoutPath = Path().apply {
                addRoundRect(RoundRect(rect, cornerRadius))
            }
            val scrimColor = Color.Black.copy(alpha = 0.65f)
            val borderColor = Color.White.copy(alpha = 0.22f)
            val borderStroke = Stroke(width = 1.dp.toPx())

            val bracketStroke = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round)
            val bracketLen = 28.dp.toPx()
            val accent = Color(0xFF7C6BFF)
            val bracketsPath = Path().apply {
                // Top-left
                moveTo(left, top + bracketLen)
                lineTo(left, top)
                lineTo(left + bracketLen, top)
                // Top-right
                moveTo(left + boxSize - bracketLen, top)
                lineTo(left + boxSize, top)
                lineTo(left + boxSize, top + bracketLen)
                // Bottom-left
                moveTo(left, top + boxSize - bracketLen)
                lineTo(left, top + boxSize)
                lineTo(left + bracketLen, top + boxSize)
                // Bottom-right
                moveTo(left + boxSize - bracketLen, top + boxSize)
                lineTo(left + boxSize, top + boxSize)
                lineTo(left + boxSize, top + boxSize - bracketLen)
            }

            onDrawBehind {
                clipPath(cutoutPath, clipOp = ClipOp.Difference) {
                    drawRect(color = scrimColor)
                }
                drawRoundRect(
                    color = borderColor,
                    topLeft = rectTopLeft,
                    size = rectSize,
                    cornerRadius = cornerRadius,
                    style = borderStroke,
                )
                drawPath(
                    path = bracketsPath,
                    color = accent,
                    style = bracketStroke,
                )
            }
        },
    )
}
