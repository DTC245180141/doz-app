package com.soullink.android.ui.components

import android.content.ClipData
import android.content.ClipDescription
import android.content.ClipboardManager
import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.PersistableBundle
import android.provider.MediaStore
import androidx.core.content.FileProvider
import com.soullink.android.BuildConfig
import com.soullink.android.security.DeviceFingerprintProvider
import java.io.File
import java.time.Instant
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.material3.ButtonDefaults
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Logout
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.AddPhotoAlternate
import androidx.compose.material.icons.filled.BatteryChargingFull
import androidx.compose.material.icons.filled.BugReport
import androidx.compose.material.icons.filled.CameraAlt
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material3.Checkbox
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.Favorite
import androidx.compose.material.icons.filled.Fingerprint
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Key
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Password
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Phone
import androidx.compose.material.icons.filled.PhotoLibrary
import androidx.compose.material.icons.filled.QrCode2
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.Security
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.GridOn
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Menu
import androidx.compose.material.icons.rounded.ShoppingBag
import androidx.compose.material.icons.rounded.QrCodeScanner
import androidx.compose.material.icons.rounded.Storefront
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedSecureTextField
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SheetValue
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.TabRowDefaults
import androidx.compose.material3.TabRowDefaults.tabIndicatorOffset
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberBottomSheetState
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import com.soullink.android.ui.media.NormalizedCropRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import org.json.JSONArray
import org.json.JSONObject
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import coil3.compose.AsyncImage
import androidx.compose.material.icons.outlined.PlayArrow as OutlinedPlayArrow
import coil3.request.CachePolicy
import coil3.request.ImageRequest
import coil3.video.VideoFrameDecoder
import coil3.video.videoFrameMillis
import com.soullink.android.security.BiometricAccountEntry
import com.soullink.android.security.BiometricAuthHelper
import com.soullink.android.security.BiometricKeyManager
import com.soullink.android.security.StrongBiometricStatus
import com.soullink.android.service.SoulLinkNotificationHelper
import com.soullink.android.service.DozMediaPlaybackController
import com.soullink.android.ui.SoulLinkStateViewModel
import com.soullink.android.ui.diagnostic.AppDiagnosticError
import com.soullink.android.ui.diagnostic.InlineErrorDiagnosticText
import com.soullink.android.ui.diagnostic.diagnosticError
import com.soullink.android.ui.diagnostic.toDiagnosticError
import com.soullink.android.ui.haptics.LocalSoulLinkHaptics
import com.soullink.android.ui.media.CacheUsageSnapshot
import com.soullink.android.ui.media.DataQualityPreference
import com.soullink.android.ui.media.EncryptedMediaModel
import com.soullink.android.ui.media.ImageFilterProcessor
import com.soullink.android.ui.media.LocalFeedImageLoader
import com.soullink.android.ui.media.LocalSoulLinkImageLoader
import com.soullink.android.ui.util.formatPostTimestamp
import com.soullink.android.ui.theme.ConfigureEdgeToEdgeDialogWindow
import com.soullink.android.ui.media.NetworkStateMonitor
import com.soullink.android.ui.media.ProtectedRemoteImageModel
import com.soullink.android.ui.media.QrCodeGenerator
import com.soullink.android.ui.media.SoulLinkCacheManager
import com.soullink.android.ui.media.SoulLinkFilterPreset
import java.io.ByteArrayOutputStream
import com.soullink.android.ui.model.UserProfileUiModel
import com.soullink.android.ui.model.FeedPostUiModel
import com.soullink.android.ui.model.toUiModel
import kotlinx.collections.immutable.toImmutableList
import com.soullink.android.ui.preferences.SoulLinkPreferences
import com.soullink.android.ui.theme.IosDivider
import com.soullink.android.ui.theme.IosPressScale
import com.soullink.android.ui.theme.LocalCouplePalette
import com.soullink.android.ui.theme.ThemeMode
import com.soullink.android.ui.theme.iosPress
import com.soullink.android.ui.theme.glass.LiquidGlassCard
import com.soullink.android.ui.theme.glass.LiquidTopAppBar
import com.soullink.android.ui.theme.glass.ProvideLiquidGlassBackdrop
import com.soullink.android.ui.theme.glass.rememberLiquidGlassBackdropState
import com.soullink.android.ui.theme.glass.rememberLiquidGlassMotionState
import com.soullink.android.ui.theme.glass.rememberLiquidGlassScrollConnection
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import uniffi.soullink_core.CoreStatusDto
import uniffi.soullink_core.PinAutoLockTimeout
import uniffi.soullink_core.SoulLinkEngine

/**
 * Màn hình con chuyên biệt "Cài đặt & Bảo mật" nằm lồng bên trong tab Hồ sơ:
 * - Ẩn thanh menu đáy khi mở để tối ưu không gian thao tác, có nút Back trên TopAppBar và BackHandler.
 * - Sắp xếp gọn gàng thành 3 nhóm thẻ tách biệt hoàn toàn với thông tin hiển thị công khai:
 *   1. **Nhóm 1: Thông tin liên hệ & Xác thực** (SĐT, Email, Xác thực QR CCCD)
 *   2. **Nhóm 2: Quyền riêng tư & Khóa ứng dụng** (Trang cá nhân riêng tư, Đổi mật khẩu, Mã PIN, Sinh trắc học, Khóa E2EE)
 *   3. **Nhóm 3: Tùy chỉnh & Phiên đăng nhập** (Chất lượng hiển thị, Thiết bị, Chạy nền, Bộ nhớ đệm, Khóa PIN ngay, Đăng xuất)
 */
@Composable
internal fun ProfileSettingsSubScreen(
    engine: SoulLinkEngine,
    status: CoreStatusDto,
    profile: UserProfileUiModel,
    themeMode: ThemeMode = ThemeMode.SYSTEM,
    onThemeModeChange: (ThemeMode) -> Unit = {},
    userStorageKey: String,
    phoneInput: String,
    onPhoneInputChange: (String) -> Unit,
    emailInput: String,
    onEmailInputChange: (String) -> Unit,
    onProfileUpdated: (UserProfileUiModel) -> Unit,
    onServerUrlUpdated: (String) -> Unit,
    onLockAppNow: () -> Unit,
    onLoggedOut: () -> Unit,
    openCccdOnStart: Boolean = false,
    onConsumedOpenCccd: () -> Unit = {},
    onBack: () -> Unit,
) {
    BackHandler(onBack = onBack)

    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()
    val lifecycleOwner = LocalLifecycleOwner.current
    val scrollState = rememberScrollState()
    val settingsBackdropState = rememberLiquidGlassBackdropState()
    val settingsMotionState = rememberLiquidGlassMotionState()
    val settingsScrollConnection = rememberLiquidGlassScrollConnection(settingsMotionState, scope)

    var showCccdDialog by rememberSaveable { mutableStateOf(false) }
    var showRevokeCccdDialog by rememberSaveable { mutableStateOf(false) }
    var showCloudStorageSubScreen by rememberSaveable { mutableStateOf(false) }
    val sensitiveLockInstantState = produceState<Instant?>(initialValue = null, profile.id, engine) {
        value = withContext(Dispatchers.IO) {
            runCatching {
                DeviceFingerprintProvider.parseIsoInstant(engine.getSensitiveChangeLockedUntil())
            }.getOrNull()
        }
    }
    val sensitiveLockInstant = sensitiveLockInstantState.value
    val isSensitiveLocked = sensitiveLockInstant != null && sensitiveLockInstant.isAfter(Instant.now())

    if (showCloudStorageSubScreen) {
        CloudStorageSettingsScreen(
            engine = engine,
            userId = profile.id,
            deviceId = status.deviceId,
            onBack = { showCloudStorageSubScreen = false },
        )
        return
    }
    var isSavingContact by remember { mutableStateOf(false) }

    // Fetch latest profile (including phone & email) from server when opening Settings & Security
    LaunchedEffect(userStorageKey) {
        val refreshed = withContext(Dispatchers.IO) {
            runCatching { engine.fetchMyProfile() }.getOrNull()
        }
        if (refreshed != null) {
            val ui = refreshed.toUiModel()
            onProfileUpdated(ui)
            if (ui.phoneNumber.isNotBlank()) {
                onPhoneInputChange(ui.phoneNumber)
            }
            if (ui.email.isNotBlank()) {
                onEmailInputChange(ui.email)
            }
        }
    }

    LaunchedEffect(openCccdOnStart) {
        if (openCccdOnStart) {
            showCccdDialog = true
            onConsumedOpenCccd()
        }
    }
    var showChangePasswordDialog by rememberSaveable { mutableStateOf(false) }
    var pinDialogMode by rememberSaveable { mutableStateOf<PinManagementMode?>(null) }
    var showForgotOldPinSheet by rememberSaveable { mutableStateOf(false) }
    var pinResetInfoBanner by remember { mutableStateOf<String?>(null) }
    var showE2eeKeyDialog by rememberSaveable { mutableStateOf(false) }
    var showDataQualityDialog by rememberSaveable { mutableStateOf(false) }
    var showActiveDevicesDialog by rememberSaveable { mutableStateOf(false) }

    val liveNetworkStatus by NetworkStateMonitor.networkStatus.collectAsState()
    val liveQualityPreference by NetworkStateMonitor.qualityPreference.collectAsState()

    var isUpdatingPrivacy by remember { mutableStateOf(false) }
    var privacyFeedback by remember { mutableStateOf<String?>(null) }
    var privacyDiagnosticError by remember { mutableStateOf<AppDiagnosticError?>(null) }
    var contactFeedback by remember { mutableStateOf<String?>(null) }
    var contactFeedbackIsError by remember { mutableStateOf(false) }
    var securityFeedback by remember { mutableStateOf<String?>(null) }

    var hasCustomPin by remember { mutableStateOf(false) }
    var isAutoLockEnabled by remember { mutableStateOf(true) }
    var autoLockTimeout by remember {
        mutableStateOf(PinAutoLockTimeout.IMMEDIATE)
    }
    var biometricAvailability by remember {
        mutableStateOf(BiometricAuthHelper.checkAvailability(context))
    }
    var canUseBiometric by remember {
        mutableStateOf(biometricAvailability == BiometricAuthHelper.BiometricAvailability.READY)
    }
    var isBiometricUnlockEnabled by remember {
        mutableStateOf(false)
    }

    LaunchedEffect(engine) {
        val sec = withContext(Dispatchers.IO) {
            runCatching { engine.getPinSecurityState() }.getOrNull()
        } ?: return@LaunchedEffect
        hasCustomPin = sec.pinEnabled
        isAutoLockEnabled = sec.autoLockEnabled
        autoLockTimeout = sec.timeoutMode
        isBiometricUnlockEnabled = sec.biometricEnabled
    }
    var pendingEnableBiometricAfterPin by remember { mutableStateOf(false) }
    var biometricHintMessage by remember { mutableStateOf<String?>(null) }
    var biometricHintIsError by remember { mutableStateOf(false) }

    var isBiometricLoginEnabled by remember(profile.username) {
        mutableStateOf(BiometricKeyManager.isAccountEnabled(context, profile.username))
    }
    var isUpdatingBiometricLogin by remember { mutableStateOf(false) }
    var biometricLoginMessage by remember { mutableStateOf<String?>(null) }
    var biometricLoginIsError by remember { mutableStateOf(false) }

    var cacheSnapshot by remember { mutableStateOf<CacheUsageSnapshot?>(null) }
    var isClearingCache by remember { mutableStateOf(false) }
    var cacheFeedback by remember { mutableStateOf<String?>(null) }
    var isIgnoringBatteryOpt by remember {
        mutableStateOf(SoulLinkNotificationHelper.isIgnoringBatteryOptimizations(context))
    }

    LaunchedEffect(Unit) {
        cacheSnapshot = SoulLinkCacheManager.measureCacheUsage(context)
        val sec = SoulLinkPreferences.migratePinSecurityToRustIfNeeded(context, engine)
        hasCustomPin = sec.pinEnabled
        isAutoLockEnabled = sec.autoLockEnabled
        autoLockTimeout = sec.timeoutMode
        isBiometricUnlockEnabled = sec.biometricEnabled
    }

    // Cập nhật lại khả năng sinh trắc học & trạng thái PIN khi quay lại từ Cài đặt hệ thống
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                biometricAvailability = BiometricAuthHelper.checkAvailability(context)
                canUseBiometric = biometricAvailability == BiometricAuthHelper.BiometricAvailability.READY
                val sec = runCatching { engine.getPinSecurityState() }.getOrNull()
                if (sec != null) {
                    hasCustomPin = sec.pinEnabled
                    isAutoLockEnabled = sec.autoLockEnabled
                    autoLockTimeout = sec.timeoutMode
                    isBiometricUnlockEnabled = sec.biometricEnabled
                }
                isIgnoringBatteryOpt = SoulLinkNotificationHelper.isIgnoringBatteryOptimizations(context)
                isBiometricLoginEnabled = BiometricKeyManager.isAccountEnabled(context, profile.username)
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val isPhoneValid = remember(phoneInput) {
        uniffi.soullink_core.isValidPhoneNumberShared(phoneInput)
    }
    val isEmailValid = remember(emailInput) {
        uniffi.soullink_core.isValidEmailShared(emailInput)
    }

    Box(modifier = Modifier.fillMaxSize()) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding()
                .imePadding()
                .verticalScroll(scrollState)
                .padding(horizontal = 16.dp)
                .padding(top = 84.dp, bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
        ) {
            // =====================================================================
            // NHÓM 0: CHUYỂN ĐỔI TÀI KHOẢN NHANH (TỐI ĐA 3 TÀI KHOẢN TRÊN THIẾT BỊ)
            // =====================================================================
            SavedAccountSwitcherCard(
                engine = engine,
                profile = profile,
                onSwitchSessionRequested = {
                    engine.logout()
                    onLoggedOut()
                },
            )

            // =====================================================================
            // NHÓM 1: THÔNG TIN LIÊN HỆ & XÁC THỰC (SĐT, Email, QR CCCD)
            // =====================================================================
            IosInsetGroupedSection(
                header = "Thông tin liên hệ & Xác thực",
                horizontalMargin = 0.dp,
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.VerifiedUser,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "Thông tin liên hệ & Xác thực",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    OutlinedTextField(
                        value = phoneInput,
                        onValueChange = { raw ->
                            onPhoneInputChange(
                                raw.filter { it.isDigit() || it == '+' || it == ' ' || it == '-' }.take(16)
                            )
                        },
                        label = { Text("Số điện thoại (0... hoặc +84...)") },
                        placeholder = { Text("Ví dụ: 0912345678 hoặc +84912345678") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Phone,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        isError = phoneInput.isNotBlank() && !isPhoneValid,
                        supportingText = if (phoneInput.isNotBlank() && !isPhoneValid) {
                            { Text("Số điện thoại phải bắt đầu bằng 0 hoặc +84 và gồm 10–11 chữ số.") }
                        } else {
                            null
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Phone),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    OutlinedTextField(
                        value = emailInput,
                        onValueChange = { onEmailInputChange(it.trim()) },
                        label = { Text("Email liên hệ (Hỗ trợ mọi tên miền)") },
                        placeholder = { Text("Ví dụ: ban@gmail.com, sv@ictu.edu.vn") },
                        leadingIcon = {
                            Icon(
                                imageVector = Icons.Default.Email,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                        },
                        isError = emailInput.isNotBlank() && !isEmailValid,
                        supportingText = if (emailInput.isNotBlank() && !isEmailValid) {
                            { Text("Định dạng email chưa hợp lệ (ví dụ: ten@domain.com hoặc @ictu.edu.vn).") }
                        } else {
                            null
                        },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                        modifier = Modifier.fillMaxWidth(),
                    )

                    contactFeedback?.takeIf { it.isNotBlank() }?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelMedium,
                            color = if (contactFeedbackIsError) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.primary
                            },
                        )
                    }

                    Button(
                        onClick = {
                            if (isSavingContact) return@Button
                            if (!isPhoneValid) {
                                haptics.onPinUnlockError()
                                contactFeedback = "Số điện thoại không hợp lệ (hỗ trợ đầu số 0... hoặc +84..., 10–11 chữ số)."
                                contactFeedbackIsError = true
                                return@Button
                            }
                            if (!isEmailValid) {
                                haptics.onPinUnlockError()
                                contactFeedback = "Định dạng Email không hợp lệ."
                                contactFeedbackIsError = true
                                return@Button
                            }
                            scope.launch {
                                isSavingContact = true
                                contactFeedback = null
                                val savedRes = withContext(Dispatchers.IO) {
                                    runCatching {
                                        engine.updateUserContactMetadata(userStorageKey, phoneInput, emailInput)
                                    }
                                }
                                savedRes.onSuccess { saved ->
                                    onPhoneInputChange(saved.phoneNumber)
                                    onEmailInputChange(saved.email)
                                    onProfileUpdated(
                                        profile.copy(
                                            phoneNumber = saved.phoneNumber,
                                            email = saved.email,
                                        )
                                    )
                                    haptics.onPinUnlockSuccess()
                                    contactFeedback = "Đã lưu thông tin liên hệ lên máy chủ!"
                                    contactFeedbackIsError = false
                                }.onFailure { err ->
                                    haptics.onPinUnlockError()
                                    contactFeedback = err.message ?: "Không thể lưu thông tin liên hệ lên máy chủ."
                                    contactFeedbackIsError = true
                                }
                                isSavingContact = false
                            }
                        },
                        enabled = !isSavingContact,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        if (isSavingContact) {
                            MeyinLoadingIndicator(
                                modifier = Modifier.size(18.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Đang lưu...")
                        } else {
                            Icon(
                                imageVector = Icons.Default.Save,
                                contentDescription = null,
                                modifier = Modifier.size(18.dp),
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Lưu thông tin liên hệ")
                        }
                    }

                    IosDivider()

                    // Xác thực Người dùng thực (QR CCCD)
                    Surface(
                        color = Color(0xFF14B8A6).copy(alpha = 0.10f),
                        border = BorderStroke(
                            1.dp,
                            Color(0xFF14B8A6).copy(alpha = if (profile.isVerifiedRealUser) 0.55f else 0.28f),
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(14.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.VerifiedUser,
                                        contentDescription = null,
                                        tint = Color(0xFF0F766E),
                                        modifier = Modifier.size(20.dp),
                                    )
                                    Text(
                                        text = "Xác thực Người dùng thực (CCCD)",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                    )
                                }
                                if (profile.isVerifiedRealUser) {
                                    VerifiedRealUserBadge()
                                }
                            }

                            Text(
                                text = if (profile.isVerifiedRealUser) {
                                    "Đã xác thực"
                                } else {
                                    "Quét nhanh mã QR trên thẻ CCCD gắn chip để xác thực tài khoản."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = if (profile.isVerifiedRealUser) 1 else Int.MAX_VALUE,
                            )

                            if (sensitiveLockInstant != null && isSensitiveLocked) {
                                val unlockTimeText = DeviceFingerprintProvider
                                    .formatLocalUnlockTime(sensitiveLockInstant)
                                    .replace("·", "•")
                                Surface(
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = "Hạn chế thiết bị mới: Đang khóa thao tác nhạy cảm (còn ${DeviceFingerprintProvider.formatRemainingDuration(sensitiveLockInstant)} • mở lúc $unlockTimeText).",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onErrorContainer,
                                        modifier = Modifier.padding(10.dp),
                                    )
                                }
                            }

                            if (!profile.isVerifiedRealUser) {
                                Button(
                                    onClick = {
                                        haptics.onSegmentTick()
                                        showCccdDialog = true
                                    },
                                    enabled = !isSensitiveLocked,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.QrCodeScanner,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Quét QR CCCD để nhận huy hiệu")
                                }
                            } else {
                                OutlinedButton(
                                    onClick = {
                                        haptics.onSegmentTick()
                                        showRevokeCccdDialog = true
                                    },
                                    enabled = !isSensitiveLocked,
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.QrCodeScanner,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Thay đổi / Xóa CCCD")
                                }
                            }
                        }
                    }
                }
            }

            // =====================================================================
            // NHÓM 2: QUYỀN RIÊNG TƯ & KHÓA ỨNG DỤNG
            // =====================================================================
            IosInsetGroupedSection(
                header = "Quyền riêng tư & Khóa ứng dụng",
                horizontalMargin = 0.dp,
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Security,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(20.dp),
                        )
                        Text(
                            text = "Quyền riêng tư & Khóa ứng dụng",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                        )
                    }

                    // Công tắc Trang cá nhân riêng tư (1 dòng gọn)
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceContainerHighest,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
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
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.VisibilityOff,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    Text(
                                        text = "Trang cá nhân riêng tư",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                IosToggleSwitch(
                                    checked = profile.isPrivate,
                                    enabled = !isUpdatingPrivacy,
                                    onCheckedChange = { nextPrivate ->
                                        if (isUpdatingPrivacy) return@IosToggleSwitch
                                        haptics.onSegmentTick()
                                        val previous = profile.isPrivate
                                        onProfileUpdated(profile.copy(isPrivate = nextPrivate))
                                        scope.launch {
                                            isUpdatingPrivacy = true
                                            privacyFeedback = null
                                            privacyDiagnosticError = null
                                            val result = withContext(Dispatchers.IO) {
                                                runCatching { engine.updatePrivacy(nextPrivate) }
                                            }
                                            result.onSuccess { confirmed ->
                                                onProfileUpdated(profile.copy(isPrivate = confirmed))
                                                haptics.onPinUnlockSuccess()
                                                privacyFeedback = if (confirmed) {
                                                    "Đã bật Trang cá nhân riêng tư"
                                                } else {
                                                    "Đã tắt Trang cá nhân riêng tư"
                                                }
                                            }.onFailure { err ->
                                                onProfileUpdated(profile.copy(isPrivate = previous))
                                                haptics.onPinUnlockError()
                                                val baseUrl = withContext(Dispatchers.IO) {
                                                    runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                                                }
                                                privacyDiagnosticError = err.toDiagnosticError(
                                                    featureName = "Profile_Privacy",
                                                    endpointOrSource = "$baseUrl/api/v1/users/me/privacy",
                                                )
                                            }
                                            isUpdatingPrivacy = false
                                        }
                                    },
                                )
                            }
                            InlineErrorDiagnosticText(
                                error = privacyDiagnosticError,
                                modifier = Modifier.fillMaxWidth(),
                            )
                            privacyFeedback?.takeIf { it.isNotBlank() }?.let { msg ->
                                Text(
                                    text = msg,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }

                    IosDivider()

                    // Đổi mật khẩu
                    SecurityActionRow(
                        icon = Icons.Default.Password,
                        title = "Đổi mật khẩu",
                        subtitle = if (sensitiveLockInstant != null && isSensitiveLocked) {
                            "Tạm khóa (${DeviceFingerprintProvider.formatRemainingDuration(sensitiveLockInstant)})"
                        } else {
                            ""
                        },
                        actionLabel = "Đổi",
                        enabled = !isSensitiveLocked,
                        onClick = {
                            haptics.onSegmentTick()
                            showChangePasswordDialog = true
                        },
                    )

                    IosDivider()

                    // Mã PIN khóa ứng dụng
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        SecurityActionRow(
                            icon = Icons.Default.Lock,
                            title = "Mã PIN khóa ứng dụng",
                            subtitle = "",
                            actionLabel = if (hasCustomPin) "Đổi PIN" else "Tạo PIN",
                            onClick = {
                                haptics.onSegmentTick()
                                pinDialogMode = if (hasCustomPin) {
                                    PinManagementMode.CHANGE
                                } else {
                                    PinManagementMode.CREATE
                                }
                            },
                        )

                        if (hasCustomPin) {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text(
                                    text = "Tự động khóa khi thoát app",
                                    style = MaterialTheme.typography.bodySmall,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.weight(1f),
                                )
                                IosToggleSwitch(
                                    checked = isAutoLockEnabled,
                                    onCheckedChange = { enabled ->
                                        haptics.onSegmentTick()
                                        isAutoLockEnabled = enabled
                                        scope.launch {
                                            val updated = withContext(Dispatchers.IO) {
                                                runCatching { engine.setAutoLockEnabled(enabled) }.getOrNull()
                                            }
                                            if (updated != null) {
                                                isAutoLockEnabled = updated.autoLockEnabled
                                            }
                                        }
                                    },
                                )
                            }

                            if (isAutoLockEnabled) {
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = "Thời gian tự động khóa",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.onSurface,
                                    )
                                    @OptIn(ExperimentalLayoutApi::class)
                                    FlowRow(
                                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        verticalArrangement = Arrangement.spacedBy(6.dp),
                                    ) {
                                        PinAutoLockTimeout.entries.forEach { option ->
                                            FilterChip(
                                                selected = autoLockTimeout == option,
                                                onClick = {
                                                    haptics.onSegmentTick()
                                                    autoLockTimeout = option
                                                    scope.launch {
                                                        val updated = withContext(Dispatchers.IO) {
                                                            runCatching { engine.setAutoLockTimeout(option) }.getOrNull()
                                                        }
                                                        if (updated != null) {
                                                            autoLockTimeout = updated.timeoutMode
                                                        }
                                                    }
                                                },
                                                label = { Text(option.displayLabel()) },
                                            )
                                        }
                                    }
                                }
                            }

                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                TextButton(
                                    onClick = {
                                        haptics.onSegmentTick()
                                        showForgotOldPinSheet = true
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = "Quên mã PIN cũ?",
                                        style = MaterialTheme.typography.labelMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                }

                                TextButton(
                                    onClick = {
                                        haptics.onSegmentTick()
                                        pinDialogMode = PinManagementMode.REMOVE
                                    },
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 2.dp),
                                ) {
                                    Text(
                                        text = "Xóa mã PIN",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = MaterialTheme.colorScheme.error,
                                    )
                                }
                            }
                        }

                        // Gộp Mở khóa app & Đăng nhập nhanh bằng Khuôn mặt / Vân tay vào 1 ô, giữ 2 Switch riêng
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHighest,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                if (biometricAvailability != BiometricAuthHelper.BiometricAvailability.UNAVAILABLE) {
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
                                            Box(
                                                contentAlignment = Alignment.Center,
                                                modifier = Modifier
                                                    .size(34.dp)
                                                    .clip(CircleShape)
                                                    .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Default.Fingerprint,
                                                    contentDescription = null,
                                                    tint = MaterialTheme.colorScheme.primary.copy(
                                                        alpha = if (hasCustomPin) 1f else 0.38f,
                                                    ),
                                                    modifier = Modifier.size(18.dp),
                                                )
                                            }
                                            Text(
                                                text = "Mở khóa app bằng Khuôn mặt / Vân tay",
                                                style = MaterialTheme.typography.bodyMedium,
                                                fontWeight = FontWeight.SemiBold,
                                                color = MaterialTheme.colorScheme.onSurface.copy(
                                                    alpha = if (hasCustomPin) 1f else 0.38f,
                                                ),
                                            )
                                        }
                                        IosToggleSwitch(
                                            checked = canUseBiometric && hasCustomPin && isBiometricUnlockEnabled,
                                            enabled = canUseBiometric,
                                            onCheckedChange = { wantEnable ->
                                                biometricHintMessage = null
                                                if (!canUseBiometric) {
                                                    biometricHintMessage =
                                                        "Vui lòng thêm dấu vân tay hoặc khuôn mặt trong Cài đặt máy trước."
                                                    biometricHintIsError = true
                                                    return@IosToggleSwitch
                                                }
                                                if (wantEnable && !hasCustomPin) {
                                                    haptics.onPinUnlockError()
                                                    biometricHintMessage =
                                                        "Vui lòng tạo mã PIN 4 số dự phòng trước khi bật."
                                                    biometricHintIsError = true
                                                    pendingEnableBiometricAfterPin = true
                                                    pinDialogMode = PinManagementMode.CREATE
                                                    return@IosToggleSwitch
                                                }
                                                haptics.onSegmentTick()
                                                scope.launch {
                                                    val next = withContext(Dispatchers.IO) {
                                                        runCatching { engine.setBiometricUnlockEnabled(wantEnable) }.getOrNull()
                                                    }
                                                    val saved = next?.biometricEnabled ?: false
                                                    isBiometricUnlockEnabled = saved
                                                    biometricHintMessage = if (saved) {
                                                        "Đã bật mở khóa bằng Khuôn mặt / Vân tay."
                                                    } else {
                                                        "Đã tắt mở khóa bằng Khuôn mặt / Vân tay."
                                                    }
                                                    biometricHintIsError = false
                                                }
                                            },
                                        )
                                    }
                                    biometricHintMessage?.takeIf { it.isNotBlank() }?.let { msg ->
                                        Text(
                                            text = msg,
                                            style = MaterialTheme.typography.labelSmall,
                                            color = if (biometricHintIsError) {
                                                MaterialTheme.colorScheme.error
                                            } else {
                                                MaterialTheme.colorScheme.primary
                                            },
                                        )
                                    }
                                    IosDivider()
                                }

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
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .size(34.dp)
                                                .clip(CircleShape)
                                                .background(MaterialTheme.colorScheme.primaryContainer),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.Fingerprint,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.primary.copy(
                                                    alpha = if (hasCustomPin) 1f else 0.38f,
                                                ),
                                                modifier = Modifier.size(18.dp),
                                            )
                                        }
                                        Text(
                                            text = "Đăng nhập nhanh bằng Khuôn mặt / Vân tay",
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface.copy(
                                                alpha = if (hasCustomPin) 1f else 0.38f,
                                            ),
                                        )
                                    }
                                    IosToggleSwitch(
                                        checked = isBiometricLoginEnabled,
                                        enabled = !isUpdatingBiometricLogin,
                                        onCheckedChange = { wantEnable ->
                                            if (isUpdatingBiometricLogin) return@IosToggleSwitch
                                            biometricLoginMessage = null
                                            if (wantEnable) {
                                                val strongStatus = BiometricKeyManager.checkStrongAvailability(context)
                                                if (strongStatus != StrongBiometricStatus.READY) {
                                                    haptics.onPinUnlockError()
                                                    biometricLoginMessage = BiometricKeyManager.availabilityErrorMessage(strongStatus)
                                                    biometricLoginIsError = true
                                                    return@IosToggleSwitch
                                                }
                                                haptics.onSegmentTick()
                                                isUpdatingBiometricLogin = true
                                                val generatedSpki = runCatching {
                                                    BiometricKeyManager.generateKeyPair(profile.username)
                                                }.getOrElse { err ->
                                                    isUpdatingBiometricLogin = false
                                                    haptics.onPinUnlockError()
                                                    biometricLoginMessage = err.message ?: "Không thể tạo khóa đăng nhập nhanh."
                                                    biometricLoginIsError = true
                                                    return@IosToggleSwitch
                                                }
                                                val localChallenge = BiometricKeyManager.createLocalVerificationChallengeB64()
                                                BiometricKeyManager.authenticateAndSign(
                                                    context = context,
                                                    username = profile.username,
                                                    challengeB64 = localChallenge,
                                                    title = "Bật đăng nhập nhanh",
                                                    subtitle = "Xác thực vân tay hoặc khuôn mặt cho @${profile.username}",
                                                    onSuccess = { _ ->
                                                        scope.launch {
                                                            val deviceName = "${Build.MANUFACTURER} ${Build.MODEL}".trim()
                                                            val res = withContext(Dispatchers.IO) {
                                                                runCatching {
                                                                    engine.registerBiometricKey(deviceName, generatedSpki)
                                                                }
                                                            }
                                                            res.onSuccess {
                                                                BiometricKeyManager.saveAccount(
                                                                    context,
                                                                    BiometricAccountEntry(
                                                                        username = profile.username,
                                                                        displayName = profile.displayName,
                                                                        avatarUrl = profile.avatarUrl,
                                                                    ),
                                                                )
                                                                isBiometricLoginEnabled = true
                                                                biometricLoginMessage = "Đã bật đăng nhập nhanh cho @${profile.username}."
                                                                biometricLoginIsError = false
                                                                haptics.onPinUnlockSuccess()
                                                            }.onFailure { err ->
                                                                BiometricKeyManager.deleteKeyOnly(profile.username)
                                                                isBiometricLoginEnabled = false
                                                                biometricLoginMessage = err.message ?: "Không thể đăng ký khóa lên máy chủ."
                                                                biometricLoginIsError = true
                                                                haptics.onPinUnlockError()
                                                            }
                                                            isUpdatingBiometricLogin = false
                                                        }
                                                    },
                                                    onCancelled = {
                                                        BiometricKeyManager.deleteKeyOnly(profile.username)
                                                        isUpdatingBiometricLogin = false
                                                    },
                                                    onError = { errMsg ->
                                                        BiometricKeyManager.deleteKeyOnly(profile.username)
                                                        isUpdatingBiometricLogin = false
                                                        biometricLoginMessage = errMsg
                                                        biometricLoginIsError = true
                                                        haptics.onPinUnlockError()
                                                    },
                                                )
                                            } else {
                                                haptics.onSegmentTick()
                                                isUpdatingBiometricLogin = true
                                                scope.launch {
                                                    withContext(Dispatchers.IO) {
                                                        runCatching { engine.deleteBiometricKey() }
                                                    }
                                                    BiometricKeyManager.deleteKeyAndAccount(context, profile.username)
                                                    isBiometricLoginEnabled = false
                                                    biometricLoginMessage = "Đã tắt đăng nhập nhanh trên máy này."
                                                    biometricLoginIsError = false
                                                    isUpdatingBiometricLogin = false
                                                    haptics.onPinUnlockSuccess()
                                                }
                                            }
                                        },
                                    )
                                }
                                biometricLoginMessage?.takeIf { it.isNotBlank() }?.let { msg ->
                                    Text(
                                        text = msg,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = if (biometricLoginIsError) {
                                            MaterialTheme.colorScheme.error
                                        } else {
                                            MaterialTheme.colorScheme.primary
                                        },
                                    )
                                }
                            }
                        }
                    }

                    IosDivider()

                    // Khóa bảo mật tin nhắn
                    SecurityActionRow(
                        icon = Icons.Default.Key,
                        title = "Sao lưu & khôi phục khóa tin nhắn",
                        actionLabel = "Quản lý",
                        onClick = {
                            haptics.onSegmentTick()
                            showE2eeKeyDialog = true
                        },
                    )

                    IosDivider()

                    // Sao lưu tin nhắn lên Cloud
                    SecurityActionRow(
                        icon = Icons.Default.Cloud,
                        title = "Sao lưu tin nhắn lên Cloud",
                        actionLabel = "Cài đặt",
                        onClick = {
                            haptics.onSegmentTick()
                            showCloudStorageSubScreen = true
                        },
                    )

                    securityFeedback?.takeIf { it.isNotBlank() }?.let { msg ->
                        Text(
                            text = msg,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.primary,
                        )
                    }
                }
            }

            // =====================================================================
            // NHÓM 3: TÙY CHỈNH & PHIÊN ĐĂNG NHẬP
            // =====================================================================
            IosInsetGroupedSection(
                header = "Tùy chỉnh & Phiên đăng nhập",
                horizontalMargin = 0.dp,
            ) {
                Column(
                    modifier = Modifier.padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "Giao diện ứng dụng",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        val themeOptions = listOf(
                            ThemeMode.DARK to "Tối (OLED)",
                            ThemeMode.LIGHT to "Sáng",
                            ThemeMode.SYSTEM to "Hệ thống",
                        )
                        IosSegmentedControl(
                            options = themeOptions.map { it.second },
                            selectedIndex = themeOptions.indexOfFirst { it.first == themeMode }.coerceAtLeast(0),
                            onSelect = { idx ->
                                val mode = themeOptions.getOrNull(idx)?.first ?: return@IosSegmentedControl
                                if (mode != themeMode) {
                                    haptics.onSegmentTick()
                                    onThemeModeChange(mode)
                                }
                            },
                            height = 36.dp,
                            cornerRadius = 11.dp,
                        )
                    }

                    IosDivider()

                    var isAutoPipEnabled by remember {
                        mutableStateOf(SoulLinkPreferences.isAutoPipEnabled(context))
                    }
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "Hình trong hình (PiP) tự động",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                        )
                        IosToggleSwitch(
                            checked = isAutoPipEnabled,
                            onCheckedChange = { enabled ->
                                haptics.onSegmentTick()
                                isAutoPipEnabled = enabled
                                DozMediaPlaybackController.setAutoPipEnabled(context, enabled)
                            },
                        )
                    }

                    IosDivider()

                    SecurityActionRow(
                        icon = Icons.Default.Tune,
                        title = "Chất lượng hiển thị",
                        actionLabel = "Tùy chỉnh",
                        onClick = {
                            haptics.onSegmentTick()
                            showDataQualityDialog = true
                        },
                    )

                    IosDivider()

                    SecurityActionRow(
                        icon = Icons.Default.Phone,
                        title = "Thiết bị đang đăng nhập",
                        actionLabel = "Quản lý",
                        onClick = {
                            haptics.onSegmentTick()
                            showActiveDevicesDialog = true
                        },
                    )

                    IosDivider()

                    SecurityActionRow(
                        icon = Icons.Default.BatteryChargingFull,
                        title = "Chạy nền & Thông báo nhanh",
                        actionLabel = if (isIgnoringBatteryOpt) "Đã bật" else "Cho phép",
                        onClick = {
                            haptics.onSegmentTick()
                            runCatching {
                                context.startActivity(
                                    SoulLinkNotificationHelper.buildIgnoreBatteryOptimizationIntent(context)
                                )
                            }.onFailure {
                                runCatching {
                                    context.startActivity(
                                        SoulLinkNotificationHelper.buildBatteryOptimizationFallbackIntent()
                                    )
                                }
                            }
                        },
                    )

                    IosDivider()

                    // Bộ nhớ đệm + Dọn cache (1 dòng gọn)
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp),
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
                                    Box(
                                        contentAlignment = Alignment.Center,
                                        modifier = Modifier
                                            .size(34.dp)
                                            .clip(CircleShape)
                                            .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)),
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.Storage,
                                            contentDescription = null,
                                            tint = MaterialTheme.colorScheme.primary,
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    Text(
                                        text = "Bộ nhớ đệm",
                                        style = MaterialTheme.typography.bodyMedium,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }

                                val meyinGradient = Brush.horizontalGradient(
                                    colors = listOf(Color(0xFF9D7BFF), Color(0xFFF43F5E)),
                                )
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .height(34.dp)
                                        .clip(RoundedCornerShape(50))
                                        .background(
                                            brush = if (!isClearingCache) {
                                                meyinGradient
                                            } else {
                                                Brush.horizontalGradient(
                                                    colors = listOf(
                                                        Color(0xFF9D7BFF).copy(alpha = 0.45f),
                                                        Color(0xFFF43F5E).copy(alpha = 0.45f),
                                                    ),
                                                )
                                            },
                                        )
                                        .clickable(enabled = !isClearingCache) {
                                            haptics.onSegmentTick()
                                            scope.launch {
                                                isClearingCache = true
                                                cacheFeedback = null
                                                val updated = runCatching {
                                                    SoulLinkCacheManager.clearAllCaches(context)
                                                }
                                                isClearingCache = false
                                                updated.onSuccess { snap ->
                                                    cacheSnapshot = snap
                                                    haptics.onPinUnlockSuccess()
                                                    cacheFeedback = "Đã dọn sạch bộ nhớ đệm!"
                                                }.onFailure { err ->
                                                    haptics.onPinUnlockError()
                                                    cacheFeedback = err.message ?: "Không thể dọn cache"
                                                }
                                            }
                                        }
                                        .padding(horizontal = 12.dp, vertical = 6.dp),
                                ) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.Center,
                                    ) {
                                        if (isClearingCache) {
                                            MeyinLoadingIndicator(
                                                modifier = Modifier.size(14.dp),
                                                strokeWidth = 2.dp,
                                                color = Color(0xFFFFFFFF),
                                            )
                                        } else {
                                            Icon(
                                                imageVector = Icons.Rounded.DeleteOutline,
                                                contentDescription = null,
                                                tint = Color(0xFFFFFFFF),
                                                modifier = Modifier.size(15.dp),
                                            )
                                            Spacer(modifier = Modifier.width(4.dp))
                                            Text(
                                                text = "Dọn cache",
                                                style = MaterialTheme.typography.labelMedium,
                                                color = Color(0xFFFFFFFF),
                                            )
                                        }
                                    }
                                }
                            }

                            cacheFeedback?.takeIf { it.isNotBlank() }?.let { msg ->
                                Text(
                                    text = msg,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                )
                            }
                        }
                    }

                    IosDivider()

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        val pinGradient = Brush.horizontalGradient(
                            colors = listOf(Color(0xFF9D7BFF), Color(0xFFF43F5E)),
                        )
                        Box(
                            contentAlignment = Alignment.Center,
                            modifier = Modifier
                                .weight(1f)
                                .height(40.dp)
                                .clip(RoundedCornerShape(50))
                                .background(pinGradient)
                                .clickable {
                                    haptics.onSegmentTick()
                                    if (hasCustomPin) {
                                        onLockAppNow()
                                    } else {
                                        pinDialogMode = PinManagementMode.CREATE
                                    }
                                },
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Lock,
                                    contentDescription = null,
                                    tint = Color(0xFFFFFFFF),
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "Khóa PIN ngay",
                                    style = MaterialTheme.typography.labelLarge,
                                    color = Color(0xFFFFFFFF),
                                )
                            }
                        }

                        var showLogoutConfirmDialog by remember { mutableStateOf(false) }

                        OutlinedButton(
                            onClick = {
                                haptics.onSegmentTick()
                                showLogoutConfirmDialog = true
                            },
                            colors = ButtonDefaults.outlinedButtonColors(
                                containerColor = Color(0xFFF43F5E).copy(alpha = 0.12f),
                                contentColor = Color(0xFFF43F5E),
                            ),
                            border = BorderStroke(1.dp, Color(0xFFF43F5E).copy(alpha = 0.45f)),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.Logout,
                                contentDescription = null,
                                tint = Color(0xFFF43F5E),
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.width(6.dp))
                            Text(
                                text = "Đăng xuất",
                                color = Color(0xFFF43F5E),
                            )
                        }

                        if (showLogoutConfirmDialog) {
                            var saveAccountOnLogout by remember { mutableStateOf(true) }
                            AlertDialog(
                                onDismissRequest = { showLogoutConfirmDialog = false },
                                title = {
                                    Text(
                                        text = "Đăng xuất khỏi Meyin",
                                        fontWeight = FontWeight.Bold,
                                    )
                                },
                                text = {
                                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                        Text(
                                            text = "Bạn có muốn lưu tài khoản @${profile.username} để đăng nhập nhanh 1 chạm lần sau không?",
                                            style = MaterialTheme.typography.bodyMedium,
                                        )
                                        Row(
                                            modifier = Modifier
                                                .fillMaxWidth()
                                                .clip(RoundedCornerShape(10.dp))
                                                .clickable { saveAccountOnLogout = !saveAccountOnLogout }
                                                .padding(vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                                        ) {
                                            Checkbox(
                                                checked = saveAccountOnLogout,
                                                onCheckedChange = { saveAccountOnLogout = it },
                                            )
                                            Text(
                                                text = "Lưu thông tin đăng nhập trên thiết bị này",
                                                style = MaterialTheme.typography.bodySmall,
                                                fontWeight = FontWeight.Medium,
                                            )
                                        }
                                    }
                                },
                                confirmButton = {
                                    Column(
                                        modifier = Modifier.fillMaxWidth(),
                                        verticalArrangement = Arrangement.spacedBy(8.dp),
                                    ) {
                                        Button(
                                            onClick = {
                                                haptics.onSegmentTick()
                                                showLogoutConfirmDialog = false
                                                scope.launch {
                                                    val targetUserId = profile.id
                                                    val targetHandle = profile.username
                                                    if (saveAccountOnLogout) {
                                                        val accessToken = withContext(Dispatchers.IO) {
                                                            runCatching {
                                                                engine.getMediaAuthHeaders("/api/v1/users/me")
                                                                    .authorization
                                                                    .removePrefix("Bearer ")
                                                                    .trim()
                                                            }.getOrDefault("")
                                                        }
                                                        val refreshToken = withContext(Dispatchers.IO) {
                                                            runCatching { engine.getCurrentRefreshToken().orEmpty() }.getOrDefault("")
                                                        }
                                                        SavedAccountSlotsStore.saveCurrentAccount(
                                                            context = context,
                                                            slot = SavedAccountSlot(
                                                                userId = targetUserId,
                                                                handle = targetHandle,
                                                                displayName = profile.displayName.ifBlank { targetHandle },
                                                                avatarUrl = profile.avatarUrl,
                                                                token = accessToken,
                                                                refreshToken = refreshToken,
                                                                isVerifiedCccd = profile.isVerifiedRealUser,
                                                            ),
                                                        )
                                                    } else {
                                                        SavedAccountSlotsStore.removeSlot(
                                                            context = context,
                                                            userId = targetUserId,
                                                            handle = targetHandle,
                                                        )
                                                    }
                                                    withContext(Dispatchers.IO) { runCatching { engine.logout() } }
                                                    onLoggedOut()
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Text(if (saveAccountOnLogout) "Lưu & Đăng xuất" else "Đăng xuất")
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                haptics.onSegmentTick()
                                                showLogoutConfirmDialog = false
                                                scope.launch {
                                                    val targetUserId = profile.id
                                                    val targetHandle = profile.username
                                                    SavedAccountSlotsStore.removeSlot(
                                                        context = context,
                                                        userId = targetUserId,
                                                        handle = targetHandle,
                                                    )
                                                    withContext(Dispatchers.IO) { runCatching { engine.logout() } }
                                                    onLoggedOut()
                                                }
                                            },
                                            modifier = Modifier.fillMaxWidth(),
                                        ) {
                                            Text(
                                                text = "Đăng xuất hẳn (Không lưu)",
                                                color = MaterialTheme.colorScheme.error,
                                            )
                                        }
                                    }
                                },
                                dismissButton = {
                                    TextButton(onClick = { showLogoutConfirmDialog = false }) {
                                        Text("Hủy")
                                    }
                                },
                            )
                        }
                    }
                }
            }

            // =====================================================================
            // NHÓM CUỐI: THÔNG TIN ỨNG DỤNG / PHIÊN BẢN
            // =====================================================================
            var showAppInfoInSettings by remember { mutableStateOf(false) }
            IosInsetGroupedSection(
                header = "Thông tin ứng dụng",
                horizontalMargin = 0.dp,
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable {
                            haptics.onSegmentTick()
                            showAppInfoInSettings = true
                        }
                        .padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Info,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(22.dp),
                    )
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        Text(
                            text = "Thông tin ứng dụng / Phiên bản",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = "Meyin · Phiên bản ${com.soullink.android.BuildConfig.VERSION_NAME}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (showAppInfoInSettings) {
                AlertDialog(
                    onDismissRequest = { showAppInfoInSettings = false },
                    title = {
                        Text(
                            text = "Meyin",
                            fontWeight = FontWeight.Bold,
                        )
                    },
                    text = {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                text = "Phiên bản: ${com.soullink.android.BuildConfig.VERSION_NAME} (${com.soullink.android.BuildConfig.VERSION_CODE})",
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Text(
                                text = "Ứng dụng nhắn tin & mạng xã hội bảo mật.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    },
                    confirmButton = {
                        TextButton(onClick = { showAppInfoInSettings = false }) {
                            Text("Đóng")
                        }
                    },
                )
            }
        }

        // TopBar kính lỏng nổi phía trên màn hình con "Cài đặt & Bảo mật" với nút Back quay về Hồ sơ
        ProvideLiquidGlassBackdrop(settingsBackdropState) {
            LiquidTopAppBar(
                modifier = Modifier.align(Alignment.TopCenter),
                applyStatusBarPadding = true,
                motionState = settingsMotionState,
                tintColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.08f),
                navigationIcon = {
                    IconButton(
                        onClick = {
                            haptics.onSegmentTick()
                            onBack()
                        },
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Quay lại Hồ sơ",
                        )
                    }
                },
                title = {
                    Text(
                        text = "Cài đặt & Bảo mật",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                },
            )
        }
    }

    // Dialog 1: Quét QR CCCD
    if (showCccdDialog) {
        CccdVerificationDialog(
            engine = engine,
            onDismiss = { showCccdDialog = false },
            onVerified = {
                showCccdDialog = false
                onProfileUpdated(profile.copy(isVerifiedRealUser = true))
                scope.launch {
                    val refreshed = withContext(Dispatchers.IO) {
                        runCatching { engine.fetchMyProfile() }.getOrNull()
                    }
                    if (refreshed != null) {
                        onProfileUpdated(
                            refreshed.toUiModel().copy(
                                phoneNumber = phoneInput,
                                email = emailInput,
                            )
                        )
                    }
                }
            },
        )
    }

    // Dialog 1B: Xác minh chính chủ để gỡ / thay đổi CCCD cũ
    if (showRevokeCccdDialog) {
        RevokeCccdDialog(
            engine = engine,
            onDismiss = { showRevokeCccdDialog = false },
            onRevoked = {
                showRevokeCccdDialog = false
                onProfileUpdated(profile.copy(isVerifiedRealUser = false))
                showCccdDialog = true
                scope.launch {
                    val refreshed = withContext(Dispatchers.IO) {
                        runCatching { engine.fetchMyProfile() }.getOrNull()
                    }
                    if (refreshed != null) {
                        onProfileUpdated(
                            refreshed.toUiModel().copy(
                                phoneNumber = phoneInput,
                                email = emailInput,
                            )
                        )
                    }
                }
            },
        )
    }

    // Dialog 2: Đổi mật khẩu tài khoản
    if (showChangePasswordDialog) {
        ChangePasswordDialog(
            engine = engine,
            onDismiss = { showChangePasswordDialog = false },
            onPasswordChanged = {
                showChangePasswordDialog = false
                securityFeedback = "Đã đổi mật khẩu tài khoản thành công!"
            },
        )
    }

    // Dialog 3: Thiết lập / Đổi / Xóa mã PIN (SHA-256 trong Rust Core SQLite)
    pinDialogMode?.let { activeMode ->
        PinSetupDialog(
            mode = activeMode,
            engine = engine,
            infoBanner = if (activeMode == PinManagementMode.CREATE) pinResetInfoBanner else null,
            skipButtonLabel = if (activeMode == PinManagementMode.CREATE && pinResetInfoBanner != null) {
                "Để sau"
            } else {
                null
            },
            onSkip = if (activeMode == PinManagementMode.CREATE && pinResetInfoBanner != null) {
                {
                    pinResetInfoBanner = null
                    pinDialogMode = null
                    securityFeedback = "Đã xóa mã PIN cũ. Bạn có thể tạo mã PIN mới bất cứ lúc nào."
                }
            } else {
                null
            },
            onForgotOldPin = if (activeMode == PinManagementMode.CHANGE || activeMode == PinManagementMode.REMOVE) {
                {
                    pinDialogMode = null
                    showForgotOldPinSheet = true
                }
            } else {
                null
            },
            onDismiss = {
                pendingEnableBiometricAfterPin = false
                pinResetInfoBanner = null
                pinDialogMode = null
            },
            onCompleted = { completedMode ->
                scope.launch {
                    if (completedMode == PinManagementMode.CREATE) {
                        withContext(Dispatchers.IO) {
                            runCatching { engine.setAutoLockEnabled(true) }
                        }
                    }
                    val shouldAutoEnableBiometric =
                        completedMode == PinManagementMode.CREATE &&
                            pendingEnableBiometricAfterPin &&
                            canUseBiometric
                    pendingEnableBiometricAfterPin = false
                    pinResetInfoBanner = null
                    var sec = withContext(Dispatchers.IO) { engine.getPinSecurityState() }
                    if (shouldAutoEnableBiometric) {
                        sec = withContext(Dispatchers.IO) {
                            runCatching { engine.setBiometricUnlockEnabled(true) }.getOrElse { sec }
                        }
                        biometricHintMessage = if (sec.biometricEnabled) {
                            "Đã tạo mã PIN 4 số và bật mở khóa bằng Khuôn mặt / Vân tay."
                        } else {
                            null
                        }
                        biometricHintIsError = false
                        securityFeedback = "Đã tạo mã PIN 4 số và bật mở khóa bằng Khuôn mặt / Vân tay!"
                    } else {
                        if (completedMode == PinManagementMode.REMOVE) {
                            biometricHintMessage = "Đã tắt mở khóa sinh trắc học vì mã PIN đã được xóa."
                            biometricHintIsError = false
                        }
                        securityFeedback = when (completedMode) {
                            PinManagementMode.CREATE -> "Đã tạo mã PIN 4 số và bật tự động khóa!"
                            PinManagementMode.CHANGE -> "Đã đổi mã PIN mới thành công!"
                            PinManagementMode.REMOVE -> "Đã xóa mã PIN bảo vệ ứng dụng."
                        }
                    }
                    hasCustomPin = sec.pinEnabled
                    isAutoLockEnabled = sec.autoLockEnabled
                    autoLockTimeout = sec.timeoutMode
                    isBiometricUnlockEnabled = sec.biometricEnabled
                    pinDialogMode = null
                }
            },
        )
    }

    if (showForgotOldPinSheet) {
        val suggestedUsername = remember(profile.username, engine) {
            profile.username.ifBlank {
                runCatching { engine.getProfileSnapshot().username }.getOrDefault("")
            }
        }
        VerifyOwnerResetPinBottomSheet(
            engine = engine,
            suggestedUsername = suggestedUsername,
            onDismiss = { showForgotOldPinSheet = false },
            onVerifiedAndCleared = {
                scope.launch {
                    val sec = withContext(Dispatchers.IO) { engine.getPinSecurityState() }
                    hasCustomPin = sec.pinEnabled
                    isAutoLockEnabled = sec.autoLockEnabled
                    autoLockTimeout = sec.timeoutMode
                    isBiometricUnlockEnabled = sec.biometricEnabled
                    biometricHintMessage = null
                    showForgotOldPinSheet = false
                    pinResetInfoBanner = "Xác minh thành công! Hãy tạo mã PIN 4 số mới"
                    securityFeedback = "Đã xóa mã PIN cũ sau khi xác minh tài khoản."
                    pinDialogMode = PinManagementMode.CREATE
                }
            },
        )
    }

    // Dialog 4: Quản lý & Sao lưu khóa E2EE (Base64 + Fingerprint)
    if (showE2eeKeyDialog) {
        E2eeKeyManagementDialog(
            engine = engine,
            status = status,
            onDismiss = { showE2eeKeyDialog = false },
        )
    }

    // Dialog 6: Tùy chọn Chất lượng dữ liệu / Hiển thị (Tự động / Luôn Cao 1080p / Luôn Thấp 720p)
    if (showDataQualityDialog) {
        DataQualityPreferenceDialog(
            selectedPreference = liveQualityPreference,
            onSelectPreference = { nextPref ->
                haptics.onSegmentTick()
                NetworkStateMonitor.setQualityPreference(context, nextPref)
            },
            onDismiss = { showDataQualityDialog = false },
        )
    }

    // Dialog 7: Danh sách thiết bị đang đăng nhập
    if (showActiveDevicesDialog) {
        ActiveDevicesDialog(
            engine = engine,
            onDismiss = { showActiveDevicesDialog = false },
        )
    }
}

