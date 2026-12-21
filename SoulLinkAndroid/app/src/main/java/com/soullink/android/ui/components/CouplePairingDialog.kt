package com.soullink.android.ui.components

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.util.Size
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Explore
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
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
import com.soullink.android.ui.diagnostic.AppDiagnosticError
import com.soullink.android.ui.diagnostic.InlineErrorDiagnosticText
import com.soullink.android.ui.diagnostic.diagnosticError
import com.soullink.android.ui.diagnostic.toDiagnosticError
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.theme.LocalCouplePalette
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.soullink_core.SoulLinkEngine

private enum class CouplePairInputMode {
    CODE_OR_ID,
    QR_SCAN,
}

/**
 * Hộp thoại Ghép đôi trực tiếp bằng Mã mời 6 ký tự / Username / User ID hoặc Quét mã QR
 * của người thương.
 */
@OptIn(ExperimentalGetImage::class)
@Composable
fun CouplePairingDialog(
    engine: SoulLinkEngine,
    myUsername: String,
    initialInviteCode: String? = null,
    onDismiss: () -> Unit,
    onPairedOrRequestSent: (String) -> Unit,
    onNavigateToFriendsTab: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val palette = LocalCouplePalette.current
    val scope = rememberCoroutineScope()

    var mode by remember { mutableStateOf(CouplePairInputMode.CODE_OR_ID) }
    var myInviteCode by remember { mutableStateOf(initialInviteCode.orEmpty()) }
    var isLoadingMyCode by remember { mutableStateOf(false) }
    var partnerInput by remember { mutableStateOf("") }
    var isSubmitting by remember { mutableStateOf(false) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }
    var diagnosticError by remember { mutableStateOf<AppDiagnosticError?>(null) }
    var scanAttemptKey by remember { mutableIntStateOf(0) }

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
        )
    }
    val cameraPermissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted
    }

    LaunchedEffect(engine) {
        if (myInviteCode.isBlank()) {
            isLoadingMyCode = true
            val codeRes = withContext(Dispatchers.IO) {
                runCatching { engine.getOrCreateCoupleInviteCode() }
            }
            codeRes.onSuccess { code ->
                if (code.isNotBlank()) {
                    myInviteCode = code
                }
            }.onFailure { err ->
                val baseUrl = withContext(Dispatchers.IO) {
                    runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                }
                diagnosticError = err.toDiagnosticError(
                    featureName = "Couple_InviteCode",
                    endpointOrSource = "$baseUrl/api/v1/couple/invite-code",
                )
            }
            isLoadingMyCode = false
        }
    }

    fun submitPartnerCodeOrId(value: String, onResetQrLock: () -> Unit = {}) {
        val trimmed = value.trim()
        if (trimmed.isEmpty() || isSubmitting) return
        isSubmitting = true
        feedbackMessage = null
        diagnosticError = null

        scope.launch {
            val result = withContext(Dispatchers.IO) {
                runCatching { engine.pairCoupleByCodeOrId(trimmed) }
            }
            isSubmitting = false
            result.onSuccess { msg ->
                haptics.onPinUnlockSuccess()
                feedbackMessage = msg
                diagnosticError = null
                onPairedOrRequestSent(msg)
            }.onFailure { err ->
                haptics.onPinUnlockError()
                val baseUrl = withContext(Dispatchers.IO) {
                    runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                }
                diagnosticError = err.toDiagnosticError(
                    featureName = "Couple_Pair",
                    endpointOrSource = "$baseUrl/api/v1/couple/pair",
                )
                onResetQrLock()
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
            shadowElevation = 8.dp,
            tonalElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Favorite,
                            contentDescription = null,
                            tint = palette.heartColor,
                        )
                        Text(
                            text = "Ghép đôi Cặp đôi E2EE",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    IconButton(
                        onClick = { if (!isSubmitting) onDismiss() },
                        enabled = !isSubmitting,
                    ) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "Đóng")
                    }
                }

                // My Invite Code / Handle box
                Surface(
                    shape = RoundedCornerShape(16.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Mã mời ghép đôi của bạn",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            val codeToDisplay = when {
                                myInviteCode.isNotBlank() -> myInviteCode
                                isLoadingMyCode -> "Đang tạo mã..."
                                myUsername.isNotBlank() -> "@$myUsername"
                                else -> "Chưa có mã"
                            }
                            Text(
                                text = codeToDisplay,
                                style = MaterialTheme.typography.titleMedium,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.ExtraBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        IconButton(
                            onClick = {
                                val textToCopy = myInviteCode.ifBlank { myUsername }
                                if (textToCopy.isNotBlank()) {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("Meyin Couple Code", textToCopy))
                                    haptics.onPinUnlockSuccess()
                                    feedbackMessage = "Đã sao chép mã: $textToCopy"
                                    diagnosticError = null
                                }
                            },
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentCopy,
                                contentDescription = "Sao chép mã mời",
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        }
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = mode == CouplePairInputMode.CODE_OR_ID,
                        onClick = {
                            haptics.onSegmentTick()
                            mode = CouplePairInputMode.CODE_OR_ID
                            feedbackMessage = null
                        },
                        label = { Text("Nhập Mã / Username / ID") },
                    )
                    FilterChip(
                        selected = mode == CouplePairInputMode.QR_SCAN,
                        onClick = {
                            haptics.onSegmentTick()
                            mode = CouplePairInputMode.QR_SCAN
                            feedbackMessage = null
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.QrCodeScanner,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        label = { Text("Quét mã QR") },
                    )
                }

                if (mode == CouplePairInputMode.CODE_OR_ID) {
                    OutlinedTextField(
                        value = partnerInput,
                        onValueChange = { partnerInput = it },
                        label = { Text("Mã mời 6 ký tự, @username hoặc ID người thương") },
                        placeholder = { Text("Ví dụ: AB29XY hoặc @nguoithuong") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )

                    Button(
                        onClick = { submitPartnerCodeOrId(partnerInput) },
                        enabled = !isSubmitting && partnerInput.isNotBlank(),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (isSubmitting) {
                            MeyinLoadingIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(if (isSubmitting) "Đang kết nối..." else "Gửi lời mời / Ghép đôi ngay")
                    }
                } else {
                    if (!hasCameraPermission) {
                        Surface(
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.QrCodeScanner,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(34.dp),
                                )
                                Text(
                                    text = "Cần cấp quyền Camera để quét mã QR mời ghép đôi của người thương.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Button(
                                    onClick = { cameraPermissionLauncher.launch(Manifest.permission.CAMERA) },
                                ) {
                                    Text("Cấp quyền Camera")
                                }
                            }
                        }
                    } else {
                        CoupleInviteQrScannerPreview(
                            resetKey = scanAttemptKey,
                            isPaused = isSubmitting,
                            onQrDetected = { rawCode ->
                                partnerInput = rawCode
                                submitPartnerCodeOrId(
                                    value = rawCode,
                                    onResetQrLock = { scanAttemptKey += 1 },
                                )
                            },
                            onCameraError = { msg ->
                                diagnosticError = diagnosticError(
                                    featureName = "Couple_QrScanner",
                                    reason = "CameraX BarcodeException",
                                    endpointOrSource = "CoupleInviteQrScannerPreview",
                                    rawDetail = msg,
                                )
                            },
                        )
                    }
                }

                if (diagnosticError != null) {
                    InlineErrorDiagnosticText(
                        error = diagnosticError,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                feedbackMessage?.takeIf { it.isNotBlank() }?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    OutlinedButton(
                        onClick = {
                            haptics.onSegmentTick()
                            onNavigateToFriendsTab()
                        },
                        enabled = !isSubmitting,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Explore,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Tìm trong Bạn bè")
                    }

                    OutlinedButton(
                        onClick = { if (!isSubmitting) onDismiss() },
                        enabled = !isSubmitting,
                    ) {
                        Text("Đóng")
                    }
                }
            }
        }
    }
}

@Composable
private fun CoupleInviteQrScannerPreview(
    resetKey: Int,
    isPaused: Boolean,
    onQrDetected: (String) -> Unit,
    onCameraError: (String) -> Unit,
) {
    SharedQrScannerView(
        modifier = Modifier
            .fillMaxWidth()
            .height(210.dp)
            .clip(RoundedCornerShape(18.dp)),
        scanResetKey = resetKey,
        isPaused = isPaused,
        oneShot = true,
        viewfinderSize = 152.dp,
        viewfinderBorderAlpha = 0.88f,
        onQrDetected = { rawValue ->
            val normalized = rawValue
                .removePrefix("soullink://couple/")
                .removePrefix("soullink:")
                .trim()
            onQrDetected(normalized)
        },
        onCameraError = onCameraError,
    )
}
