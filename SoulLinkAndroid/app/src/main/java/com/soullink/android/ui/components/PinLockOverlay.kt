package com.soullink.android.ui.components

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutLinearInEasing
import androidx.compose.animation.core.keyframes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Backspace
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import com.soullink.android.security.BiometricAuthHelper
import com.soullink.android.service.SoulLinkEngineProvider
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.preferences.SoulLinkPreferences
import com.soullink.android.ui.theme.glass.LiquidGlassBackdropState
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.persistentListOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.soullink_core.SoulLinkEngine

private val PinRows: ImmutableList<ImmutableList<String>> = persistentListOf(
    persistentListOf("1", "2", "3"),
    persistentListOf("4", "5", "6"),
    persistentListOf("7", "8", "9"),
)

enum class PinManagementMode {
    CREATE,
    CHANGE,
    REMOVE,
}

private enum class PinSetupStep {
    VERIFY_CURRENT,
    ENTER_NEW,
    CONFIRM_NEW,
}

private const val MAX_PIN_FAILED_ATTEMPTS = 5
private val UNIFFI_API_DETAIL_REGEX = Regex(
    pattern = """^code=[^,]+,\s*detail=(.*)$""",
    options = setOf(RegexOption.DOT_MATCHES_ALL),
)

private fun computeRemainingLockoutSeconds(lockoutUntilMs: Long): Int {
    if (lockoutUntilMs <= 0L) return 0
    val remainingMs = lockoutUntilMs - System.currentTimeMillis()
    return if (remainingMs <= 0L) 0 else ((remainingMs + 999L) / 1000L).toInt()
}

private fun isInternetAvailable(context: Context): Boolean {
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return true
    val network = cm.activeNetwork ?: return false
    val caps = cm.getNetworkCapabilities(network) ?: return false
    return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
}

private fun mapVerifyOwnerError(err: Throwable): String {
    val className = err::class.java.simpleName
    val raw = (err.message ?: err.cause?.message).orEmpty().trim()
    val unwrapped = when {
        raw.startsWith("reason=") -> raw.removePrefix("reason=").trim()
        UNIFFI_API_DETAIL_REGEX.matches(raw) -> {
            UNIFFI_API_DETAIL_REGEX.matchEntire(raw)?.groupValues?.getOrNull(1)?.trim().orEmpty()
        }
        else -> raw
    }
    val lower = "$className $unwrapped".lowercase()
    val isOfflineOrNetwork = className.equals("Network", ignoreCase = true) ||
        className.equals("NetworkException", ignoreCase = true) ||
        lower.contains("connectexception") ||
        lower.contains("sockettimeoutexception") ||
        lower.contains("unknownhostexception") ||
        lower.contains("network is unreachable") ||
        lower.contains("failed to lookup") ||
        lower.contains("name or service not known") ||
        lower.contains("networkerror") ||
        lower.contains("cloudflare tunnel")
    if (isOfflineOrNetwork) {
        return "Cần kết nối mạng để xác minh mật khẩu tài khoản với máy chủ."
    }
    return unwrapped.ifBlank { "Xác minh tài khoản thất bại, vui lòng thử lại." }
}

/**
 * Màn hình khóa ứng dụng toàn màn hình (bề mặt phẳng tiêu chuẩn Material 3).
 * Chặn toàn bộ thao tác chạm & nút Back cho tới khi người dùng:
 * 1. Xác thực Sinh trắc học thành công, hoặc
 * 2. Nhập đúng mã PIN 4 số dự phòng (băm SHA-256), hoặc
 * 3. Xác minh chủ sở hữu bằng Tài khoản + Mật khẩu khi quên mã PIN.
 */
@Composable
fun AppPinLockOverlay(
    backdropState: LiquidGlassBackdropState,
    biometricEnabled: Boolean = false,
    biometricPromptEpoch: Int = 0,
    engine: SoulLinkEngine? = null,
    currentUsername: String? = null,
    onUnlocked: () -> Unit,
) {
    val context = LocalContext.current
    val activeEngine = remember(engine, context) { engine ?: SoulLinkEngineProvider.get(context) }
    val lifecycleOwner = LocalLifecycleOwner.current
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()

    var resolvedUsername by remember(currentUsername) {
        mutableStateOf(currentUsername?.trim().orEmpty())
    }

    var enteredPin by remember { mutableStateOf("") }
    var isVerifying by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var failedAttempts by remember { mutableIntStateOf(0) }
    var lockoutUntilMs by remember { mutableLongStateOf(0L) }
    var remainingLockoutSecs by remember { mutableIntStateOf(0) }

    LaunchedEffect(activeEngine, currentUsername) {
        val (sec, uname) = withContext(Dispatchers.IO) {
            val s = runCatching { activeEngine.getPinSecurityState() }.getOrNull()
            val u = currentUsername?.trim()?.takeIf { it.isNotEmpty() }
                ?: runCatching { activeEngine.getProfileSnapshot().username.trim() }.getOrDefault("")
            s to u
        }
        if (sec != null) {
            failedAttempts = sec.failedAttempts
            lockoutUntilMs = sec.lockoutUntilMs
            remainingLockoutSecs = computeRemainingLockoutSeconds(sec.lockoutUntilMs)
        }
        if (resolvedUsername.isEmpty() && uname.isNotEmpty()) {
            resolvedUsername = uname
        }
    }
    var showForgotPinSheet by rememberSaveable { mutableStateOf(false) }
    var showCreateNewPinAfterReset by rememberSaveable { mutableStateOf(false) }
    var resetSuccessBanner by remember { mutableStateOf<String?>(null) }
    val shakeOffset = remember { Animatable(0f) }

    val isLockedOut = remainingLockoutSecs > 0

    LaunchedEffect(lockoutUntilMs) {
        if (lockoutUntilMs <= 0L) {
            remainingLockoutSecs = 0
            return@LaunchedEffect
        }
        while (true) {
            val secs = computeRemainingLockoutSeconds(lockoutUntilMs)
            remainingLockoutSecs = secs
            if (secs <= 0) {
                lockoutUntilMs = 0L
                failedAttempts = 0
                errorMessage = null
                break
            }
            delay(500L)
        }
    }

    // Kiểm tra thiết bị hỗ trợ sinh trắc học & người dùng đã bật tính năng mở khóa sinh trắc học
    val canUseBiometric = remember(context, biometricEnabled, biometricPromptEpoch) {
        biometricEnabled && BiometricAuthHelper.canUseBiometric(context)
    }
    var isBiometricPromptShowing by remember { mutableStateOf(false) }
    var lastTriggeredBiometricEpoch by rememberSaveable { mutableIntStateOf(-1) }
    var activeBiometricCancel by remember { mutableStateOf<(() -> Unit)?>(null) }

    // Chặn nút Back vật lý / cử chỉ vuốt quay lại khi ứng dụng đang khóa
    BackHandler(enabled = true) {}

    fun launchBiometricPrompt() {
        if (!canUseBiometric || isVerifying || isBiometricPromptShowing || isLockedOut) return
        if (!lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return

        errorMessage = null
        isBiometricPromptShowing = true
        activeBiometricCancel = BiometricAuthHelper.authenticate(
            context = context,
            title = "Mở khóa Meyin",
            subtitle = "Xác thực bằng Khuôn mặt 3D hoặc Vân tay",
            description = "Đưa khuôn mặt vào khung hình hoặc chạm cảm biến. Chọn \"Dùng mã PIN\" để nhập PIN 4 số.",
            onSuccess = {
                // Xác thực sinh trắc học thành công -> mở khóa ứng dụng ngay lập tức
                isBiometricPromptShowing = false
                activeBiometricCancel = null
                haptics.onPinUnlockSuccess()
                onUnlocked()
            },
            onFallbackToPin = { _, fallbackMessage ->
                // Người dùng bấm "Dùng mã PIN", hủy hộp thoại hoặc quét sinh trắc học thất bại:
                // Pop-up sinh trắc học đã ẩn, giữ nguyên bàn phím nhập mã PIN 4 số để mở khóa dự phòng.
                isBiometricPromptShowing = false
                activeBiometricCancel = null
                if (!fallbackMessage.isNullOrBlank()) {
                    errorMessage = fallbackMessage
                }
            },
            onAttemptFailed = {
                haptics.onPinUnlockError()
                errorMessage = "Không nhận diện được sinh trắc học. Vui lòng thử lại hoặc nhập mã PIN 4 số."
            },
        )
    }

    // Tự động bật pop-up BiometricPrompt ngay khi app mở / quay lại foreground ở trạng thái khóa
    LaunchedEffect(canUseBiometric, biometricPromptEpoch, isLockedOut) {
        if (canUseBiometric && !isLockedOut && biometricPromptEpoch > 0 && lastTriggeredBiometricEpoch != biometricPromptEpoch) {
            lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
                if (lastTriggeredBiometricEpoch == biometricPromptEpoch || isBiometricPromptShowing) {
                    return@repeatOnLifecycle
                }
                // Đợi khung hình Compose gắn focus cửa sổ hoàn tất + 150ms ổn định trước khi bật hộp thoại hệ thống
                withFrameNanos { }
                delay(150L)
                if (canUseBiometric &&
                    !isLockedOut &&
                    lastTriggeredBiometricEpoch != biometricPromptEpoch &&
                    !isBiometricPromptShowing
                ) {
                    lastTriggeredBiometricEpoch = biometricPromptEpoch
                    launchBiometricPrompt()
                }
            }
        }
    }

    // Dọn dẹp hộp thoại sinh trắc học nếu overlay bị gỡ khỏi composition
    DisposableEffect(Unit) {
        onDispose {
            activeBiometricCancel?.invoke()
            activeBiometricCancel = null
        }
    }

    fun triggerErrorShake(msg: String) {
        haptics.onPinUnlockError()
        errorMessage = msg
        enteredPin = ""
        scope.launch {
            shakeOffset.snapTo(0f)
            shakeOffset.animateTo(
                targetValue = 0f,
                animationSpec = keyframes {
                    durationMillis = 260
                    (-28f) at 36 using FastOutLinearInEasing
                    28f at 74 using FastOutLinearInEasing
                    (-20f) at 112 using FastOutLinearInEasing
                    20f at 150 using FastOutLinearInEasing
                    (-10f) at 188 using FastOutLinearInEasing
                    8f at 224 using FastOutLinearInEasing
                    0f at 260
                },
            )
        }
    }

    fun handleDigit(digit: String) {
        if (isVerifying || isLockedOut || enteredPin.length >= 4) return
        haptics.onPinDigitTap()
        errorMessage = null
        val updated = enteredPin + digit
        enteredPin = updated

        if (updated.length == 4) {
            isVerifying = true
            scope.launch {
                val (ok, latestState) = withContext(Dispatchers.IO) {
                    val verified = runCatching { activeEngine.verifyPin(updated) }.getOrDefault(false)
                    val sec = runCatching { activeEngine.getPinSecurityState() }.getOrNull()
                    verified to sec
                }
                isVerifying = false
                if (ok) {
                    failedAttempts = 0
                    lockoutUntilMs = 0L
                    remainingLockoutSecs = 0
                    haptics.onPinUnlockSuccess()
                    onUnlocked()
                } else {
                    val nextFailed = latestState?.failedAttempts
                        ?: (failedAttempts + 1).coerceAtMost(MAX_PIN_FAILED_ATTEMPTS)
                    val nextLockoutUntil = latestState?.lockoutUntilMs ?: 0L
                    failedAttempts = nextFailed
                    lockoutUntilMs = nextLockoutUntil
                    remainingLockoutSecs = computeRemainingLockoutSeconds(nextLockoutUntil)
                    if (nextLockoutUntil > System.currentTimeMillis()) {
                        triggerErrorShake(
                            "Bạn đã nhập sai $MAX_PIN_FAILED_ATTEMPTS lần liên tiếp. Vui lòng chờ 60 giây."
                        )
                    } else {
                        triggerErrorShake(
                            "Mã PIN không chính xác ($nextFailed/$MAX_PIN_FAILED_ATTEMPTS lần). Vui lòng thử lại."
                        )
                    }
                }
            }
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = {},
            )
            .safeDrawingPadding()
            .padding(horizontal = 24.dp, vertical = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            contentColor = MaterialTheme.colorScheme.onSurface,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
            shadowElevation = 6.dp,
            tonalElevation = 0.dp,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 24.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                    modifier = Modifier.size(64.dp),
                ) {
                    Box(
                        modifier = Modifier.fillMaxSize(),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Lock,
                            contentDescription = "Khóa ứng dụng",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(28.dp),
                        )
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "Meyin đang khóa",
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                )
                Spacer(modifier = Modifier.height(6.dp))
                val currentErrorMessage = errorMessage
                Text(
                    text = when {
                        isLockedOut -> "Tạm khóa nhập mã PIN để bảo vệ tài khoản"
                        currentErrorMessage != null -> currentErrorMessage
                        canUseBiometric -> "Quét Khuôn mặt / Vân tay hoặc nhập mã PIN 4 chữ số"
                        else -> "Nhập mã PIN 4 chữ số để tiếp tục"
                    },
                    style = MaterialTheme.typography.bodySmall,
                    color = if (isLockedOut || currentErrorMessage != null) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    textAlign = TextAlign.Center,
                )

                if (isLockedOut) {
                    Spacer(modifier = Modifier.height(14.dp))
                    Surface(
                        color = MaterialTheme.colorScheme.errorContainer,
                        contentColor = MaterialTheme.colorScheme.onErrorContainer,
                        shape = RoundedCornerShape(14.dp),
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.error.copy(alpha = 0.35f)),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Icon(
                                imageVector = Icons.Default.Warning,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                                modifier = Modifier.size(20.dp),
                            )
                            Text(
                                text = "Đã nhập sai 5 lần liên tiếp. Thử lại sau ${remainingLockoutSecs}s",
                                style = MaterialTheme.typography.bodySmall,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    }
                }

                Spacer(modifier = Modifier.height(20.dp))

                PinDotsRow(
                    enteredLength = enteredPin.length,
                    shakeOffsetPx = shakeOffset.value,
                )

                Spacer(modifier = Modifier.height(24.dp))

                PinNumericKeypad(
                    enabled = !isVerifying && !isLockedOut,
                    canDelete = enteredPin.isNotEmpty() && !isLockedOut,
                    showBiometricButton = canUseBiometric && !isLockedOut,
                    onBiometricClick = ::launchBiometricPrompt,
                    onDigitClick = ::handleDigit,
                    onBackspaceClick = {
                        if (enteredPin.isNotEmpty() && !isLockedOut) {
                            haptics.onPinDigitTap()
                            enteredPin = enteredPin.dropLast(1)
                        }
                    },
                )

                if (canUseBiometric && !isBiometricPromptShowing && !isLockedOut) {
                    Spacer(modifier = Modifier.height(10.dp))
                    TextButton(
                        onClick = {
                            haptics.onSegmentTick()
                            launchBiometricPrompt()
                        },
                        enabled = !isVerifying,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Fingerprint,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Mở khóa bằng Khuôn mặt / Vân tay")
                    }
                }

                Spacer(modifier = Modifier.height(6.dp))
                TextButton(
                    onClick = {
                        haptics.onSegmentTick()
                        showForgotPinSheet = true
                    },
                    enabled = !isVerifying,
                ) {
                    Text(
                        text = "Quên mã PIN?",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
            }
        }
    }

    if (showForgotPinSheet) {
        VerifyOwnerResetPinBottomSheet(
            engine = activeEngine,
            suggestedUsername = resolvedUsername,
            onDismiss = { showForgotPinSheet = false },
            onVerifiedAndCleared = {
                failedAttempts = 0
                lockoutUntilMs = 0L
                remainingLockoutSecs = 0
                enteredPin = ""
                errorMessage = null
                showForgotPinSheet = false
                resetSuccessBanner = "Xác minh thành công! Hãy tạo mã PIN 4 số mới"
                showCreateNewPinAfterReset = true
            },
        )
    }

    if (showCreateNewPinAfterReset) {
        PinSetupDialog(
            mode = PinManagementMode.CREATE,
            engine = activeEngine,
            infoBanner = resetSuccessBanner,
            skipButtonLabel = "Bỏ qua, vào thẳng ứng dụng",
            onSkip = {
                showCreateNewPinAfterReset = false
                resetSuccessBanner = null
                haptics.onPinUnlockSuccess()
                onUnlocked()
            },
            onDismiss = {
                showCreateNewPinAfterReset = false
                resetSuccessBanner = null
                onUnlocked()
            },
            onCompleted = {
                scope.launch {
                    withContext(Dispatchers.IO) {
                        runCatching { activeEngine.setAutoLockEnabled(true) }
                    }
                    showCreateNewPinAfterReset = false
                    resetSuccessBanner = null
                    onUnlocked()
                }
            },
        )
    }
}

/**
 * ModalBottomSheet "Xác minh tài khoản để đặt lại mã PIN" (bề mặt phẳng tiêu chuẩn Material 3).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun VerifyOwnerResetPinBottomSheet(
    engine: SoulLinkEngine,
    suggestedUsername: String,
    onDismiss: () -> Unit,
    onVerifiedAndCleared: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val cleanSuggestedUsername = remember(suggestedUsername) {
        suggestedUsername.trim().trimStart('@').trim()
    }
    var usernameInput by rememberSaveable { mutableStateOf("") }
    var passwordInput by rememberSaveable { mutableStateOf("") }
    var passwordVisible by rememberSaveable { mutableStateOf(false) }
    var isSubmitting by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    fun submitVerification() {
        if (isSubmitting) return
        val cleanUser = usernameInput.trim().trimStart('@').trim()
        if (cleanUser.isEmpty() || passwordInput.isEmpty()) {
            haptics.onPinUnlockError()
            errorMessage = "Vui lòng nhập đầy đủ tên đăng nhập và mật khẩu tài khoản."
            return
        }
        if (!isInternetAvailable(context)) {
            haptics.onPinUnlockError()
            errorMessage = "Cần kết nối mạng để xác minh mật khẩu tài khoản với máy chủ."
            return
        }

        isSubmitting = true
        errorMessage = null
        scope.launch {
            val verifyRes = withContext(Dispatchers.IO) {
                runCatching { engine.verifyOwner(cleanUser, passwordInput) }
            }
            verifyRes.onSuccess { verified ->
                if (verified) {
                    withContext(Dispatchers.IO) {
                        runCatching { engine.clearPin() }
                        SoulLinkPreferences.clearLegacyPinStorage(context)
                    }
                    isSubmitting = false
                    haptics.onPinUnlockSuccess()
                    onVerifiedAndCleared()
                } else {
                    isSubmitting = false
                    haptics.onPinUnlockError()
                    errorMessage = "Xác minh tài khoản thất bại, vui lòng thử lại."
                }
            }.onFailure { err ->
                isSubmitting = false
                haptics.onPinUnlockError()
                errorMessage = mapVerifyOwnerError(err)
            }
        }
    }

    ModalBottomSheet(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        sheetState = sheetState,
        dragHandle = null,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Default.VerifiedUser,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Xác minh tài khoản để đặt lại mã PIN",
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

            Text(
                text = "Nhập đúng tên đăng nhập và mật khẩu của tài khoản đang đăng nhập trên thiết bị này để xóa mã PIN cũ.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (cleanSuggestedUsername.isNotBlank()) {
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    shape = RoundedCornerShape(14.dp),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Person,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Text(
                            text = "Tài khoản trên thiết bị: @$cleanSuggestedUsername",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                        )
                    }
                }
            }

            OutlinedTextField(
                value = usernameInput,
                onValueChange = {
                    usernameInput = it.replace("\r", "").replace("\n", "")
                    errorMessage = null
                },
                label = { Text("Tên đăng nhập (@username)") },
                placeholder = {
                    Text(cleanSuggestedUsername.ifBlank { "Nhập tên đăng nhập" })
                },
                prefix = { Text("@") },
                singleLine = true,
                enabled = !isSubmitting,
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Ascii,
                    imeAction = ImeAction.Next,
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            OutlinedTextField(
                value = passwordInput,
                onValueChange = {
                    passwordInput = it
                    errorMessage = null
                },
                label = { Text("Mật khẩu tài khoản") },
                placeholder = { Text("Nhập mật khẩu đăng nhập") },
                singleLine = true,
                enabled = !isSubmitting,
                visualTransformation = if (passwordVisible) {
                    VisualTransformation.None
                } else {
                    PasswordVisualTransformation()
                },
                trailingIcon = {
                    IconButton(
                        onClick = { passwordVisible = !passwordVisible },
                        enabled = !isSubmitting,
                    ) {
                        Icon(
                            imageVector = if (passwordVisible) {
                                Icons.Default.VisibilityOff
                            } else {
                                Icons.Default.Visibility
                            },
                            contentDescription = if (passwordVisible) "Ẩn mật khẩu" else "Hiện mật khẩu",
                        )
                    }
                },
                keyboardOptions = KeyboardOptions(
                    keyboardType = KeyboardType.Password,
                    imeAction = ImeAction.Done,
                ),
                keyboardActions = KeyboardActions(
                    onDone = { submitVerification() },
                ),
                modifier = Modifier.fillMaxWidth(),
            )

            errorMessage?.takeIf { it.isNotBlank() }?.let { errMsg ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    contentColor = MaterialTheme.colorScheme.onErrorContainer,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = errMsg,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = onDismiss,
                    enabled = !isSubmitting,
                    modifier = Modifier.weight(1f),
                ) {
                    Text("Hủy")
                }
                Button(
                    onClick = { submitVerification() },
                    enabled = !isSubmitting && usernameInput.isNotBlank() && passwordInput.isNotEmpty(),
                    modifier = Modifier.weight(1.4f),
                ) {
                    if (isSubmitting) {
                        MeyinLoadingIndicator(
                            modifier = Modifier.size(16.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(if (isSubmitting) "Đang xác minh..." else "Xác nhận mở khóa")
                }
            }
        }
    }
}

/**
 * Dialog thiết lập / đổi / xóa mã PIN 4 số (bề mặt phẳng tiêu chuẩn Material 3):
 * - CREATE: nhập mã PIN 4 số mới 2 lần để xác nhận, băm SHA-256 và lưu cục bộ.
 * - CHANGE: xác minh PIN hiện tại -> nhập PIN mới 2 lần (hỗ trợ "Quên mã PIN cũ?").
 * - REMOVE: xác minh PIN hiện tại -> xóa PIN & tắt tự động khóa (hỗ trợ "Quên mã PIN cũ?").
 */
@Composable
fun PinSetupDialog(
    mode: PinManagementMode = PinManagementMode.CREATE,
    engine: SoulLinkEngine? = null,
    infoBanner: String? = null,
    skipButtonLabel: String? = null,
    onSkip: (() -> Unit)? = null,
    onForgotOldPin: (() -> Unit)? = null,
    onDismiss: () -> Unit,
    onCompleted: (PinManagementMode) -> Unit,
) {
    val context = LocalContext.current
    val activeEngine = remember(engine, context) { engine ?: SoulLinkEngineProvider.get(context) }
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()

    var step by remember(mode) {
        mutableStateOf(
            when (mode) {
                PinManagementMode.CREATE -> PinSetupStep.ENTER_NEW
                PinManagementMode.CHANGE, PinManagementMode.REMOVE -> PinSetupStep.VERIFY_CURRENT
            }
        )
    }
    var enteredPin by remember(mode) { mutableStateOf("") }
    var pendingNewPin by remember(mode) { mutableStateOf("") }
    var isSaving by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var failedAttempts by remember(mode) { mutableIntStateOf(0) }
    var lockoutUntilMs by remember(mode) { mutableLongStateOf(0L) }
    var remainingLockoutSecs by remember(mode) { mutableIntStateOf(0) }

    LaunchedEffect(activeEngine, mode) {
        val sec = withContext(Dispatchers.IO) {
            runCatching { activeEngine.getPinSecurityState() }.getOrNull()
        } ?: return@LaunchedEffect
        failedAttempts = sec.failedAttempts
        lockoutUntilMs = sec.lockoutUntilMs
        remainingLockoutSecs = computeRemainingLockoutSeconds(sec.lockoutUntilMs)
    }
    val shakeOffset = remember { Animatable(0f) }

    val isCurrentVerifyLockedOut = step == PinSetupStep.VERIFY_CURRENT && remainingLockoutSecs > 0

    LaunchedEffect(lockoutUntilMs, step) {
        if (lockoutUntilMs <= 0L) {
            remainingLockoutSecs = 0
            return@LaunchedEffect
        }
        while (true) {
            val secs = computeRemainingLockoutSeconds(lockoutUntilMs)
            remainingLockoutSecs = secs
            if (secs <= 0) {
                lockoutUntilMs = 0L
                failedAttempts = 0
                errorMsg = null
                break
            }
            delay(500L)
        }
    }

    fun triggerError(msg: String) {
        haptics.onPinUnlockError()
        errorMsg = msg
        enteredPin = ""
        scope.launch {
            shakeOffset.snapTo(0f)
            shakeOffset.animateTo(
                targetValue = 0f,
                animationSpec = keyframes {
                    durationMillis = 260
                    (-24f) at 36 using FastOutLinearInEasing
                    24f at 74 using FastOutLinearInEasing
                    (-16f) at 112 using FastOutLinearInEasing
                    16f at 150 using FastOutLinearInEasing
                    (-8f) at 188 using FastOutLinearInEasing
                    6f at 224 using FastOutLinearInEasing
                    0f at 260
                },
            )
        }
    }

    fun handleDigit(digit: String) {
        if (isSaving || isCurrentVerifyLockedOut || enteredPin.length >= 4) return
        haptics.onPinDigitTap()
        errorMsg = null
        val updated = enteredPin + digit
        enteredPin = updated

        if (updated.length < 4) return

        when (step) {
            PinSetupStep.VERIFY_CURRENT -> {
                isSaving = true
                scope.launch {
                    val (ok, latestState) = withContext(Dispatchers.IO) {
                        val verified = runCatching { activeEngine.verifyPin(updated) }.getOrDefault(false)
                        val sec = runCatching { activeEngine.getPinSecurityState() }.getOrNull()
                        verified to sec
                    }
                    if (!ok) {
                        isSaving = false
                        val nextFailed = latestState?.failedAttempts
                            ?: (failedAttempts + 1).coerceAtMost(MAX_PIN_FAILED_ATTEMPTS)
                        val nextLockoutUntil = latestState?.lockoutUntilMs ?: 0L
                        failedAttempts = nextFailed
                        lockoutUntilMs = nextLockoutUntil
                        remainingLockoutSecs = computeRemainingLockoutSeconds(nextLockoutUntil)
                        if (nextLockoutUntil > System.currentTimeMillis()) {
                            triggerError("Đã nhập sai 5 lần liên tiếp. Vui lòng thử lại sau 60s.")
                        } else {
                            triggerError("Mã PIN hiện tại không đúng ($nextFailed/$MAX_PIN_FAILED_ATTEMPTS)")
                        }
                        return@launch
                    }
                    failedAttempts = 0
                    lockoutUntilMs = 0L
                    remainingLockoutSecs = 0
                    if (mode == PinManagementMode.REMOVE) {
                        val cleared = withContext(Dispatchers.IO) {
                            runCatching {
                                val res = activeEngine.clearPin()
                                SoulLinkPreferences.clearLegacyPinStorage(context)
                                res
                            }
                        }
                        isSaving = false
                        if (cleared.isSuccess) {
                            haptics.onPinUnlockSuccess()
                            onCompleted(PinManagementMode.REMOVE)
                        } else {
                            triggerError("Không thể xóa mã PIN. Vui lòng thử lại.")
                        }
                    } else {
                        isSaving = false
                        enteredPin = ""
                        step = PinSetupStep.ENTER_NEW
                    }
                }
            }
            PinSetupStep.ENTER_NEW -> {
                pendingNewPin = updated
                enteredPin = ""
                step = PinSetupStep.CONFIRM_NEW
            }
            PinSetupStep.CONFIRM_NEW -> {
                if (updated != pendingNewPin) {
                    pendingNewPin = ""
                    step = PinSetupStep.ENTER_NEW
                    triggerError("Mã PIN xác nhận không khớp. Vui lòng nhập lại từ đầu.")
                    return
                }
                isSaving = true
                scope.launch {
                    val saved = withContext(Dispatchers.IO) {
                        runCatching { activeEngine.saveNewPin(updated) }
                    }
                    isSaving = false
                    if (saved.isSuccess) {
                        haptics.onPinUnlockSuccess()
                        onCompleted(mode)
                    } else {
                        pendingNewPin = ""
                        step = PinSetupStep.ENTER_NEW
                        triggerError(
                            saved.exceptionOrNull()?.message ?: "Không thể lưu mã PIN. Vui lòng thử lại.",
                        )
                    }
                }
            }
        }
    }

    val headerTitle = when (mode) {
        PinManagementMode.CREATE -> "Tạo mã PIN bảo mật"
        PinManagementMode.CHANGE -> "Đổi mã PIN"
        PinManagementMode.REMOVE -> "Xóa mã PIN"
    }

    val stepSubtitle = when (step) {
        PinSetupStep.VERIFY_CURRENT -> if (mode == PinManagementMode.REMOVE) {
            "Nhập mã PIN hiện tại để xác nhận xóa"
        } else {
            "Bước 1/3 · Nhập mã PIN hiện tại"
        }
        PinSetupStep.ENTER_NEW -> if (mode == PinManagementMode.CREATE) {
            "Bước 1/2 · Nhập mã PIN 4 chữ số mới"
        } else {
            "Bước 2/3 · Nhập mã PIN 4 chữ số mới"
        }
        PinSetupStep.CONFIRM_NEW -> if (mode == PinManagementMode.CREATE) {
            "Bước 2/2 · Nhập lại mã PIN 4 số để xác nhận"
        } else {
            "Bước 3/3 · Nhập lại mã PIN mới để xác nhận"
        }
    }

    Dialog(
        onDismissRequest = { if (!isSaving) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
        ) {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(24.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                shadowElevation = 8.dp,
                tonalElevation = 0.dp,
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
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
                                imageVector = if (mode == PinManagementMode.REMOVE) {
                                    Icons.Default.DeleteOutline
                                } else {
                                    Icons.Default.Shield
                                },
                                contentDescription = null,
                                tint = if (mode == PinManagementMode.REMOVE) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                            )
                            Text(
                                text = headerTitle,
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                        }
                        IconButton(
                            onClick = { if (!isSaving) onDismiss() },
                            enabled = !isSaving,
                        ) {
                            Icon(imageVector = Icons.Default.Close, contentDescription = "Đóng")
                        }
                    }

                    if (!infoBanner.isNullOrBlank()) {
                        Spacer(modifier = Modifier.height(6.dp))
                        Surface(
                            color = MaterialTheme.colorScheme.primaryContainer,
                            contentColor = MaterialTheme.colorScheme.onPrimaryContainer,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier.size(18.dp),
                                )
                                Text(
                                    text = infoBanner,
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                )
                            }
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    val currentVerifyError = errorMsg
                    Text(
                        text = when {
                            isCurrentVerifyLockedOut ->
                                "Đã nhập sai 5 lần liên tiếp. Thử lại sau ${remainingLockoutSecs}s"
                            currentVerifyError != null -> currentVerifyError
                            else -> stepSubtitle
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = if (isCurrentVerifyLockedOut || currentVerifyError != null) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        textAlign = TextAlign.Center,
                    )

                    Spacer(modifier = Modifier.height(18.dp))

                    PinDotsRow(
                        enteredLength = enteredPin.length,
                        shakeOffsetPx = shakeOffset.value,
                    )

                    Spacer(modifier = Modifier.height(22.dp))

                    PinNumericKeypad(
                        enabled = !isSaving && !isCurrentVerifyLockedOut,
                        canDelete = enteredPin.isNotEmpty() && !isCurrentVerifyLockedOut,
                        onDigitClick = ::handleDigit,
                        onBackspaceClick = {
                            if (enteredPin.isNotEmpty() && !isCurrentVerifyLockedOut) {
                                haptics.onPinDigitTap()
                                enteredPin = enteredPin.dropLast(1)
                            }
                        },
                    )

                    if (step == PinSetupStep.VERIFY_CURRENT && onForgotOldPin != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        TextButton(
                            onClick = {
                                haptics.onSegmentTick()
                                onForgotOldPin()
                            },
                            enabled = !isSaving,
                        ) {
                            Text(
                                text = "Quên mã PIN cũ?",
                                style = MaterialTheme.typography.labelLarge,
                                fontWeight = FontWeight.SemiBold,
                            )
                        }
                    } else if (mode == PinManagementMode.CREATE && skipButtonLabel != null && onSkip != null) {
                        Spacer(modifier = Modifier.height(8.dp))
                        TextButton(
                            onClick = {
                                haptics.onSegmentTick()
                                onSkip()
                            },
                            enabled = !isSaving,
                        ) {
                            Text(
                                text = skipButtonLabel,
                                style = MaterialTheme.typography.labelLarge,
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun PinDotsRow(
    enteredLength: Int,
    shakeOffsetPx: Float,
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(18.dp),
        modifier = Modifier.graphicsLayer {
            translationX = shakeOffsetPx
        },
    ) {
        repeat(4) { index ->
            val filled = index < enteredLength
            Box(
                modifier = Modifier
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(
                        if (filled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.7f)
                        }
                    )
                    .border(
                        width = 1.2.dp,
                        color = if (filled) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.outline.copy(alpha = 0.7f)
                        },
                        shape = CircleShape,
                    ),
            )
        }
    }
}

@Composable
private fun PinNumericKeypad(
    enabled: Boolean,
    canDelete: Boolean,
    showBiometricButton: Boolean = false,
    onBiometricClick: () -> Unit = {},
    onDigitClick: (String) -> Unit,
    onBackspaceClick: () -> Unit,
) {
    Column(
        verticalArrangement = Arrangement.spacedBy(14.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        for (row in PinRows) {
            Row(horizontalArrangement = Arrangement.spacedBy(22.dp)) {
                for (digit in row) {
                    PinDigitKey(
                        digit = digit,
                        enabled = enabled,
                        onClick = { onDigitClick(digit) },
                    )
                }
            }
        }

        Row(
            horizontalArrangement = Arrangement.spacedBy(22.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (showBiometricButton) {
                Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.primaryContainer,
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                    modifier = Modifier
                        .size(68.dp)
                        .clip(CircleShape)
                        .clickable(enabled = enabled, onClick = onBiometricClick),
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier.fillMaxSize(),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Fingerprint,
                            contentDescription = "Mở khóa bằng Khuôn mặt / Vân tay",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(30.dp),
                        )
                    }
                }
            } else {
                Spacer(modifier = Modifier.size(68.dp))
            }

            PinDigitKey(
                digit = "0",
                enabled = enabled,
                onClick = { onDigitClick("0") },
            )

            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(68.dp)
                    .clip(CircleShape)
                    .clickable(enabled = enabled && canDelete, onClick = onBackspaceClick),
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Backspace,
                    contentDescription = "Xóa số",
                    tint = if (canDelete) {
                        MaterialTheme.colorScheme.onSurface
                    } else {
                        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.45f)
                    },
                )
            }
        }
    }
}

@Composable
private fun PinDigitKey(
    digit: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        contentColor = MaterialTheme.colorScheme.onSurface,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
        modifier = Modifier
            .size(68.dp)
            .clip(CircleShape)
            .clickable(enabled = enabled, onClick = onClick),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.fillMaxSize(),
        ) {
            Text(
                text = digit,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface,
            )
        }
    }
}
