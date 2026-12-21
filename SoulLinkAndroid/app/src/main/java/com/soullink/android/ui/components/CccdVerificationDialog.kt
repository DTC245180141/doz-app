package com.soullink.android.ui.components

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.soullink.android.ui.diagnostic.AppDiagnosticError
import com.soullink.android.ui.diagnostic.InlineErrorDiagnosticText
import com.soullink.android.ui.diagnostic.diagnosticError
import com.soullink.android.ui.diagnostic.toDiagnosticError
import com.soullink.android.ui.haptics.rememberSoulLinkHaptics
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.soullink_core.SoulLinkEngine

private enum class CccdVerifyMode {
    QR_SCAN,
    MANUAL,
}

/**
 * Dialog xác thực tài khoản "Người dùng thực" bằng quét QR góc phải trên thẻ CCCD gắn chip
 * thông qua Google ML Kit Barcode Scanning (xử lý trực tiếp trên RAM, không lưu ảnh ra đĩa).
 */
@Composable
fun CccdVerificationDialog(
    engine: SoulLinkEngine,
    onDismiss: () -> Unit,
    onVerified: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = rememberSoulLinkHaptics()
    val scope = rememberCoroutineScope()

    var mode by remember { mutableStateOf(CccdVerifyMode.QR_SCAN) }
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var hasRequestedCameraOnce by rememberSaveable { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted || (
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
            )
    }

    LaunchedEffect(mode, hasCameraPermission) {
        if (mode == CccdVerifyMode.QR_SCAN && !hasCameraPermission && !hasRequestedCameraOnce) {
            hasRequestedCameraOnce = true
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasCameraPermission = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA,
                ) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var cccdNumberInput by remember { mutableStateOf("") }
    var birthYearInput by remember { mutableStateOf("") }
    var isSubmitting by remember { mutableStateOf(false) }
    var diagnosticError by remember { mutableStateOf<AppDiagnosticError?>(null) }
    var isScanLocked by remember { mutableStateOf(false) }

    fun submitVerification(
        qrPayload: String?,
        cccdNumber: String?,
        birthYear: Int?,
    ) {
        if (isSubmitting) return
        isSubmitting = true
        diagnosticError = null
        scope.launch {
            val preValidationError = withContext(Dispatchers.Default) {
                runCatching {
                    val cleanQr = qrPayload?.trim()?.takeIf { it.isNotEmpty() }
                    val cleanCccd = cccdNumber?.trim()?.takeIf { it.isNotEmpty() }
                    when {
                        cleanQr != null -> {
                            val parsed = engine.parseCccdQr(cleanQr)
                            if (!parsed.isValid) {
                                error(parsed.errorReason ?: "Mã QR CCCD không hợp lệ")
                            }
                        }
                        cleanCccd != null -> {
                            val parsed = engine.validateManualCccd(cleanCccd, birthYear)
                            if (!parsed.isValid) {
                                error(parsed.errorReason ?: "Số CCCD không hợp lệ")
                            }
                        }
                        else -> error("Vui lòng quét mã QR CCCD hoặc nhập số CCCD 12 chữ số")
                    }
                }.exceptionOrNull()
            }
            if (preValidationError != null) {
                isSubmitting = false
                haptics.onPinUnlockError()
                diagnosticError = preValidationError.toDiagnosticError(
                    featureName = "Profile_CCCD_Validate",
                    endpointOrSource = "rust-core::domain::qr",
                )
                return@launch
            }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    engine.verifyCccd(
                        qrPayload = qrPayload,
                        cccdNumber = cccdNumber,
                        birthYear = birthYear,
                    )
                }
            }
            isSubmitting = false
            result.onSuccess {
                haptics.onPinUnlockSuccess()
                onVerified()
            }.onFailure { err ->
                haptics.onPinUnlockError()
                val baseUrl = withContext(Dispatchers.IO) {
                    runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                }
                diagnosticError = err.toDiagnosticError(
                    featureName = "Profile_CCCD",
                    endpointOrSource = "$baseUrl/api/v1/account/verify-cccd",
                )
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
        ) {
            Column(
                modifier = Modifier
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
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
                            imageVector = Icons.Default.VerifiedUser,
                            contentDescription = null,
                            tint = Color(0xFF0F766E),
                        )
                        Text(
                            text = "Xác thực Người dùng thực",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    IconButton(
                        onClick = { if (!isSubmitting) onDismiss() },
                        enabled = !isSubmitting,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Đóng",
                        )
                    }
                }

                Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = Color(0xFF14B8A6).copy(alpha = 0.10f),
                    border = BorderStroke(1.dp, Color(0xFF14B8A6).copy(alpha = 0.28f)),
                ) {
                    Row(
                        modifier = Modifier.padding(10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Shield,
                            contentDescription = null,
                            tint = Color(0xFF0F766E),
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Ảnh camera chỉ xử lý tức thì trên RAM bằng ML Kit và được xóa ngay. Máy chủ tuyệt đối không lưu ảnh hay số CCCD gốc (chỉ lưu mã băm SHA-256 chống tài khoản ảo).",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = mode == CccdVerifyMode.QR_SCAN,
                        onClick = {
                            if (!isSubmitting) {
                                haptics.onSegmentTick()
                                mode = CccdVerifyMode.QR_SCAN
                                isScanLocked = false
                                diagnosticError = null
                            }
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.QrCodeScanner,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        label = { Text("Quét QR CCCD") },
                    )
                    FilterChip(
                        selected = mode == CccdVerifyMode.MANUAL,
                        onClick = {
                            if (!isSubmitting) {
                                haptics.onSegmentTick()
                                mode = CccdVerifyMode.MANUAL
                                diagnosticError = null
                            }
                        },
                        label = { Text("Nhập thủ công") },
                    )
                }

                if (mode == CccdVerifyMode.QR_SCAN) {
                    if (!hasCameraPermission) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.QrCodeScanner,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(36.dp),
                                )
                                Text(
                                    text = "Cần quyền Camera để quét mã QR ở góc phải mặt trước thẻ CCCD gắn chip.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Button(
                                    onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                                ) {
                                    Text("Cấp quyền Camera")
                                }
                            }
                        }
                    } else {
                        CccdQrCameraPreview(
                            isPaused = isSubmitting || isScanLocked,
                            onQrDetected = { rawQr ->
                                if (isSubmitting || isScanLocked) return@CccdQrCameraPreview
                                isScanLocked = true
                                haptics.onSegmentTick()
                                submitVerification(
                                    qrPayload = rawQr,
                                    cccdNumber = null,
                                    birthYear = null,
                                )
                            },
                            onCameraError = { msg ->
                                diagnosticError = diagnosticError(
                                    featureName = "Profile_CCCD_Camera",
                                    reason = "CameraX BarcodeException",
                                    endpointOrSource = "CccdQrCameraPreview",
                                    rawDetail = msg,
                                )
                            },
                        )
                        Text(
                            text = "Đưa mã QR trên góc thẻ CCCD vào khung hình để nhận diện tự động trong ~1 giây.",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                } else {
                    OutlinedTextField(
                        value = cccdNumberInput,
                        onValueChange = { raw ->
                            val digits = raw.filter { it.isDigit() }.take(12)
                            cccdNumberInput = digits
                        },
                        label = { Text("Số CCCD (12 chữ số)") },
                        placeholder = { Text("Ví dụ: 079098001234") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = birthYearInput,
                        onValueChange = { raw ->
                            birthYearInput = raw.filter { it.isDigit() }.take(4)
                        },
                        label = { Text("Năm sinh (tùy chọn để đối chiếu)") },
                        placeholder = { Text("Ví dụ: 1998") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = {
                            val trimmed = cccdNumberInput.trim()
                            if (trimmed.length != 12) {
                                diagnosticError = diagnosticError(
                                    featureName = "Profile_CCCD",
                                    reason = "ValidationError (CCCD Length)",
                                    endpointOrSource = "CccdVerificationDialog",
                                    rawDetail = "Số CCCD phải gồm đúng 12 chữ số.",
                                )
                                return@Button
                            }
                            val parsedYear = birthYearInput.trim().takeIf { it.isNotEmpty() }?.toIntOrNull()
                            submitVerification(
                                qrPayload = null,
                                cccdNumber = trimmed,
                                birthYear = parsedYear,
                            )
                        },
                        enabled = !isSubmitting && cccdNumberInput.length == 12,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (isSubmitting) {
                            MeyinLoadingIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                        }
                        Text(if (isSubmitting) "Đang xác thực..." else "Xác thực ngay")
                    }
                }

                InlineErrorDiagnosticText(
                    error = diagnosticError,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (mode == CccdVerifyMode.QR_SCAN && isScanLocked && !isSubmitting) {
                    OutlinedButton(
                        onClick = {
                            haptics.onSegmentTick()
                            diagnosticError = null
                            isScanLocked = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Quét lại")
                    }
                }

                if (isSubmitting && mode == CccdVerifyMode.QR_SCAN) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        MeyinLoadingIndicator(
                            modifier = Modifier.size(18.dp),
                            strokeWidth = 2.dp,
                        )
                        Spacer(modifier = Modifier.size(8.dp))
                        Text(
                            text = "Đang đối chiếu định dạng CCCD...",
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    OutlinedButton(
                        onClick = { if (!isSubmitting) onDismiss() },
                        enabled = !isSubmitting,
                    ) {
                        Text("Để sau")
                    }
                }
            }
        }
    }
}

/**
 * Dialog xác minh chính chủ để gỡ/thay đổi CCCD đã liên kết:
 * - Tab 1: Quét lại mã QR trên thẻ CCCD cũ.
 * - Tab 2: Nhập Họ và tên đầy đủ + Số CCCD cũ (12 chữ số).
 */
@Composable
fun RevokeCccdDialog(
    engine: SoulLinkEngine,
    onDismiss: () -> Unit,
    onRevoked: () -> Unit,
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = rememberSoulLinkHaptics()
    val scope = rememberCoroutineScope()

    var mode by remember { mutableStateOf(CccdVerifyMode.QR_SCAN) }
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    var hasRequestedCameraOnce by rememberSaveable { mutableStateOf(false) }
    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
    ) { granted ->
        hasCameraPermission = granted || (
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED
            )
    }

    LaunchedEffect(mode, hasCameraPermission) {
        if (mode == CccdVerifyMode.QR_SCAN && !hasCameraPermission && !hasRequestedCameraOnce) {
            hasRequestedCameraOnce = true
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasCameraPermission = ContextCompat.checkSelfPermission(
                    context,
                    Manifest.permission.CAMERA,
                ) == PackageManager.PERMISSION_GRANTED
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    var fullNameInput by remember { mutableStateOf("") }
    var cccdNumberInput by remember { mutableStateOf("") }
    var isSubmitting by remember { mutableStateOf(false) }
    var diagnosticError by remember { mutableStateOf<AppDiagnosticError?>(null) }
    var isScanLocked by remember { mutableStateOf(false) }

    fun submitRevoke(
        qrPayload: String?,
        fullName: String?,
        cccdNumber: String?,
    ) {
        if (isSubmitting) return
        isSubmitting = true
        diagnosticError = null
        scope.launch {
            val preValidationError = withContext(Dispatchers.Default) {
                runCatching {
                    val cleanQr = qrPayload?.trim()?.takeIf { it.isNotEmpty() }
                    val cleanName = fullName?.trim()?.takeIf { it.isNotEmpty() }
                    val cleanCccd = cccdNumber?.trim()?.takeIf { it.isNotEmpty() }
                    when {
                        cleanQr != null -> {
                            val parsed = engine.parseCccdQr(cleanQr)
                            if (!parsed.isValid) {
                                error(parsed.errorReason ?: "Mã QR CCCD không hợp lệ")
                            }
                        }
                        cleanCccd != null -> {
                            if (cleanName == null) {
                                error("Vui lòng nhập đầy đủ Họ và tên theo thẻ CCCD cũ")
                            }
                            val parsed = engine.validateManualCccd(cleanCccd, null)
                            if (!parsed.isValid) {
                                error(parsed.errorReason ?: "Số CCCD không hợp lệ")
                            }
                        }
                        else -> error("Vui lòng quét mã QR CCCD cũ hoặc nhập Họ tên và Số CCCD 12 chữ số")
                    }
                }.exceptionOrNull()
            }
            if (preValidationError != null) {
                isSubmitting = false
                haptics.onPinUnlockError()
                diagnosticError = preValidationError.toDiagnosticError(
                    featureName = "Profile_CCCD_Revoke_Validate",
                    endpointOrSource = "rust-core::domain::qr",
                )
                return@launch
            }
            val result = withContext(Dispatchers.IO) {
                runCatching {
                    engine.revokeCccd(
                        qrPayload = qrPayload,
                        fullName = fullName,
                        cccdNumber = cccdNumber,
                    )
                }
            }
            isSubmitting = false
            result.onSuccess {
                haptics.onPinUnlockSuccess()
                onRevoked()
            }.onFailure { err ->
                haptics.onPinUnlockError()
                val baseUrl = withContext(Dispatchers.IO) {
                    runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                }
                diagnosticError = err.toDiagnosticError(
                    featureName = "Profile_CCCD_Revoke",
                    endpointOrSource = "$baseUrl/api/v1/users/verify-cccd/revoke",
                )
            }
        }
    }

    Dialog(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
        ) {
            Column(
                modifier = Modifier
                    .imePadding()
                    .verticalScroll(rememberScrollState())
                    .padding(18.dp),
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
                            imageVector = Icons.Default.VerifiedUser,
                            contentDescription = null,
                            tint = Color(0xFF0F766E),
                        )
                        Text(
                            text = "Xác minh gỡ / đổi CCCD",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    IconButton(
                        onClick = { if (!isSubmitting) onDismiss() },
                        enabled = !isSubmitting,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "Đóng",
                        )
                    }
                }

                Text(
                    text = "Để bảo vệ tài khoản chính chủ, vui lòng quét lại mã QR CCCD cũ hoặc nhập đúng Họ tên và Số CCCD đã liên kết trước khi thay đổi.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(
                        selected = mode == CccdVerifyMode.QR_SCAN,
                        onClick = {
                            if (!isSubmitting) {
                                haptics.onSegmentTick()
                                mode = CccdVerifyMode.QR_SCAN
                                isScanLocked = false
                                diagnosticError = null
                            }
                        },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.QrCodeScanner,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                        },
                        label = { Text("Quét mã QR CCCD cũ") },
                    )
                    FilterChip(
                        selected = mode == CccdVerifyMode.MANUAL,
                        onClick = {
                            if (!isSubmitting) {
                                haptics.onSegmentTick()
                                mode = CccdVerifyMode.MANUAL
                                diagnosticError = null
                            }
                        },
                        label = { Text("Nhập Họ tên & Số CCCD") },
                    )
                }

                if (mode == CccdVerifyMode.QR_SCAN) {
                    if (!hasCameraPermission) {
                        Surface(
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp),
                            color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                        ) {
                            Column(
                                modifier = Modifier.padding(16.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.QrCodeScanner,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(36.dp),
                                )
                                Text(
                                    text = "Cần quyền Camera để quét mã QR trên thẻ CCCD cũ.",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                Button(
                                    onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                                ) {
                                    Text("Cấp quyền Camera")
                                }
                            }
                        }
                    } else {
                        CccdQrCameraPreview(
                            isPaused = isSubmitting || isScanLocked,
                            onQrDetected = { rawQr ->
                                if (isSubmitting || isScanLocked) return@CccdQrCameraPreview
                                isScanLocked = true
                                haptics.onSegmentTick()
                                submitRevoke(
                                    qrPayload = rawQr,
                                    fullName = null,
                                    cccdNumber = null,
                                )
                            },
                            onCameraError = { msg ->
                                diagnosticError = diagnosticError(
                                    featureName = "Profile_CCCD_Revoke_Camera",
                                    reason = "CameraX BarcodeException",
                                    endpointOrSource = "CccdQrCameraPreview",
                                    rawDetail = msg,
                                )
                            },
                        )
                    }
                } else {
                    OutlinedTextField(
                        value = fullNameInput,
                        onValueChange = { fullNameInput = it },
                        label = { Text("Họ và tên đầy đủ (theo CCCD cũ)") },
                        placeholder = { Text("Ví dụ: NGUYEN VAN A") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    OutlinedTextField(
                        value = cccdNumberInput,
                        onValueChange = { raw ->
                            cccdNumberInput = raw.filter { it.isDigit() }.take(12)
                        },
                        label = { Text("Số CCCD cũ (12 chữ số)") },
                        placeholder = { Text("Ví dụ: 079098001234") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = {
                            val cleanName = fullNameInput.trim()
                            val cleanCccd = cccdNumberInput.trim()
                            if (cleanName.isEmpty()) {
                                diagnosticError = diagnosticError(
                                    featureName = "Profile_CCCD_Revoke",
                                    reason = "ValidationError (Empty Full Name)",
                                    endpointOrSource = "RevokeCccdDialog",
                                    rawDetail = "Vui lòng nhập đầy đủ Họ và tên theo thẻ CCCD cũ.",
                                )
                                return@Button
                            }
                            if (cleanCccd.length != 12) {
                                diagnosticError = diagnosticError(
                                    featureName = "Profile_CCCD_Revoke",
                                    reason = "ValidationError (CCCD Length)",
                                    endpointOrSource = "RevokeCccdDialog",
                                    rawDetail = "Số CCCD phải gồm đúng 12 chữ số.",
                                )
                                return@Button
                            }
                            submitRevoke(
                                qrPayload = null,
                                fullName = cleanName,
                                cccdNumber = cleanCccd,
                            )
                        },
                        enabled = !isSubmitting && fullNameInput.isNotBlank() && cccdNumberInput.length == 12,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (isSubmitting) {
                            MeyinLoadingIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(modifier = Modifier.size(8.dp))
                        }
                        Text(if (isSubmitting) "Đang xác minh..." else "Xác nhận xóa CCCD cũ")
                    }
                }

                InlineErrorDiagnosticText(
                    error = diagnosticError,
                    modifier = Modifier.fillMaxWidth(),
                )

                if (mode == CccdVerifyMode.QR_SCAN && isScanLocked && !isSubmitting) {
                    OutlinedButton(
                        onClick = {
                            haptics.onSegmentTick()
                            diagnosticError = null
                            isScanLocked = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text("Quét lại")
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    OutlinedButton(
                        onClick = { if (!isSubmitting) onDismiss() },
                        enabled = !isSubmitting,
                    ) {
                        Text("Hủy")
                    }
                }
            }
        }
    }
}

@Composable
private fun CccdQrCameraPreview(
    isPaused: Boolean,
    onQrDetected: (String) -> Unit,
    onCameraError: (String) -> Unit,
) {
    SharedQrScannerView(
        modifier = Modifier
            .fillMaxWidth()
            .height(230.dp)
            .clip(RoundedCornerShape(18.dp)),
        // Giữ scanResetKey cố định để retry chỉ reset cờ khóa quét, không khởi tạo lại CameraX/ML Kit.
        scanResetKey = 0,
        isPaused = isPaused,
        oneShot = false,
        viewfinderSize = 164.dp,
        viewfinderBorderAlpha = 0.88f,
        viewfinderBorderColor = Color(0xFF14B8A6),
        qrFilter = { value ->
            val firstSegment = value.substringBefore('|').trim()
            firstSegment.length == 12 && firstSegment.all { it.isDigit() }
        },
        onQrDetected = onQrDetected,
        onCameraError = onCameraError,
    )
}
