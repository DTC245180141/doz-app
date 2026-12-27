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
import androidx.compose.foundation.interaction.MutableInteractionSource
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

import com.soullink.android.ui.theme.meyinPressScale

@Composable
internal fun ProfileMenuSheetRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    onClick: () -> Unit,
) {
    val interactionSource = remember { MutableInteractionSource() }
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .meyinPressScale(interactionSource = interactionSource)
            .clip(RoundedCornerShape(14.dp))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onClick,
            ),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(20.dp),
            )
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                modifier = Modifier.weight(1f),
            )
            Icon(
                imageVector = Icons.Rounded.ChevronRight,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}


@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun ProSellerApplyBottomSheet(
    stateViewModel: SoulLinkStateViewModel,
    onDismiss: () -> Unit,
) {
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val categories = remember {
        listOf("Đồ công nghệ", "Thời trang", "Đồ gia dụng", "Mỹ phẩm & Làm đẹp", "Khác")
    }
    var shopName by rememberSaveable { mutableStateOf("") }
    var shopCategory by rememberSaveable { mutableStateOf(categories.first()) }
    var description by rememberSaveable { mutableStateOf("") }
    var isSubmitting by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = { if (!isSubmitting) onDismiss() },
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 14.dp),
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
                        imageVector = Icons.Rounded.Storefront,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Đăng ký Bán chuyên (Pro Shop)",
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

            OutlinedTextField(
                value = shopName,
                onValueChange = { if (it.length <= 100) shopName = it },
                label = { Text("Tên cửa hàng *") },
                placeholder = { Text("Ví dụ: Minh Audio Store") },
                singleLine = true,
                enabled = !isSubmitting,
                modifier = Modifier.fillMaxWidth(),
            )

            Text(
                text = "Danh mục kinh doanh chính",
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.SemiBold,
            )
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                for (cat in categories) {
                    FilterChip(
                        selected = shopCategory == cat,
                        onClick = {
                            if (!isSubmitting) {
                                haptics.onSegmentTick()
                                shopCategory = cat
                            }
                        },
                        label = { Text(cat) },
                    )
                }
            }

            OutlinedTextField(
                value = description,
                onValueChange = { if (it.length <= 2000) description = it },
                label = { Text("Mô tả ngắn về cửa hàng *") },
                placeholder = { Text("Giới thiệu sản phẩm kinh doanh, khu vực giao dịch, cam kết uy tín...") },
                minLines = 3,
                maxLines = 5,
                enabled = !isSubmitting,
                modifier = Modifier.fillMaxWidth(),
            )

            if (!errorMsg.isNullOrBlank()) {
                Text(
                    text = errorMsg.orEmpty(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            Button(
                onClick = {
                    val cleanName = shopName.trim()
                    val cleanDesc = description.trim()
                    if (cleanName.isEmpty()) {
                        errorMsg = "Vui lòng nhập tên cửa hàng."
                        haptics.onPinUnlockError()
                        return@Button
                    }
                    if (cleanDesc.isEmpty()) {
                        errorMsg = "Vui lòng nhập mô tả ngắn về cửa hàng."
                        haptics.onPinUnlockError()
                        return@Button
                    }
                    scope.launch {
                        isSubmitting = true
                        errorMsg = null
                        stateViewModel.applyProSeller(
                            shopName = cleanName,
                            shopCategory = shopCategory,
                            description = cleanDesc,
                        ).onSuccess {
                            haptics.onPinUnlockSuccess()
                            onDismiss()
                        }.onFailure { err ->
                            haptics.onPinUnlockError()
                            errorMsg = err.message ?: "Không thể gửi hồ sơ đăng ký."
                        }
                        isSubmitting = false
                    }
                },
                enabled = !isSubmitting,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (isSubmitting) {
                    MeyinLoadingIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text(if (isSubmitting) "Đang gửi hồ sơ..." else "Gửi hồ sơ đăng ký Bán chuyên")
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
internal fun BugReportModalBottomSheet(
    engine: SoulLinkEngine,
    profile: UserProfileUiModel,
    userStorageKey: String,
    phoneInput: String,
    emailInput: String,
    onEmailSaved: (String) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var description by rememberSaveable { mutableStateOf("") }
    var selectedImageUris by remember { mutableStateOf<List<Uri>>(emptyList()) }
    var isSendingEmail by remember { mutableStateOf(false) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }
    var feedbackIsError by remember { mutableStateOf(false) }

    var showQuickEmailEditor by rememberSaveable { mutableStateOf(false) }
    var quickEmailDraft by rememberSaveable(emailInput) { mutableStateOf(emailInput) }
    var quickEmailError by remember { mutableStateOf<String?>(null) }

    val imagePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(3),
    ) { uris ->
        if (uris.isNotEmpty()) {
            haptics.onSegmentTick()
            selectedImageUris = (selectedImageUris + uris).distinct().take(3)
        }
    }

    val currentEmail = profile.email.ifBlank { emailInput }.trim()
    val hasEmail = currentEmail.isNotBlank()

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        dragHandle = null,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .imePadding()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 18.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp),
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
                        imageVector = Icons.Default.BugReport,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Báo cáo sự cố & Góp ý",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                IconButton(onClick = onDismiss) {
                    Icon(imageVector = Icons.Default.Close, contentDescription = "Đóng")
                }
            }

            if (!hasEmail) {
                Surface(
                    color = Color(0xFFFFF4E5),
                    contentColor = Color(0xFF663C00),
                    border = BorderStroke(1.dp, Color(0xFFF59E0B).copy(alpha = 0.4f)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier.padding(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = "Hãy cập nhật Email cá nhân trong Hồ sơ để tài khoản hoạt động ổn định và nhận phản hồi hỗ trợ nhanh hơn.",
                            style = MaterialTheme.typography.bodySmall,
                        )
                        if (!showQuickEmailEditor) {
                            OutlinedButton(
                                onClick = {
                                    haptics.onSegmentTick()
                                    showQuickEmailEditor = true
                                    quickEmailError = null
                                },
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Email,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text("Cập nhật Email ngay", style = MaterialTheme.typography.labelMedium)
                            }
                        } else {
                            OutlinedTextField(
                                value = quickEmailDraft,
                                onValueChange = {
                                    quickEmailDraft = it.trim()
                                    quickEmailError = null
                                },
                                label = { Text("Email cá nhân") },
                                placeholder = { Text("ten@domain.com") },
                                singleLine = true,
                                isError = quickEmailError != null,
                                supportingText = quickEmailError?.let { errText -> { Text(errText) } },
                                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End),
                            ) {
                                TextButton(onClick = { showQuickEmailEditor = false }) {
                                    Text("Để sau")
                                }
                                Button(
                                    onClick = {
                                        val candidate = quickEmailDraft.trim()
                                        if (candidate.isBlank() || !android.util.Patterns.EMAIL_ADDRESS.matcher(candidate).matches()) {
                                            quickEmailError = "Định dạng Email chưa hợp lệ."
                                            haptics.onPinUnlockError()
                                            return@Button
                                        }
                                        scope.launch {
                                            val savedRes = withContext(Dispatchers.IO) {
                                                runCatching {
                                                    engine.updateUserContactMetadata(userStorageKey, phoneInput, candidate)
                                                }
                                            }
                                            savedRes.onSuccess { saved ->
                                                onEmailSaved(saved.email)
                                                showQuickEmailEditor = false
                                                haptics.onPinUnlockSuccess()
                                                feedbackMessage = "Đã lưu Email cá nhân: ${saved.email}"
                                                feedbackIsError = false
                                            }.onFailure { err ->
                                                quickEmailError = err.message ?: "Không thể lưu Email lên máy chủ."
                                                haptics.onPinUnlockError()
                                            }
                                        }
                                    },
                                ) {
                                    Text("Lưu Email")
                                }
                            }
                        }
                    }
                }
            }

            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                    Text(
                        text = "Ảnh chụp màn hình lỗi (${selectedImageUris.size}/3)",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.SemiBold,
                    )
                    OutlinedButton(
                        onClick = {
                            haptics.onSegmentTick()
                            imagePicker.launch(
                                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                            )
                        },
                        enabled = selectedImageUris.size < 3 && !isSendingEmail,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.AddPhotoAlternate,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Chọn ảnh", style = MaterialTheme.typography.labelMedium)
                    }
                }

                if (selectedImageUris.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        selectedImageUris.forEach { uri ->
                            Box(modifier = Modifier.size(76.dp)) {
                                AsyncImage(
                                    model = uri,
                                    contentDescription = "Ảnh lỗi đính kèm",
                                    contentScale = ContentScale.Crop,
                                    modifier = Modifier
                                        .fillMaxSize()
                                        .clip(RoundedCornerShape(12.dp))
                                        .border(
                                            1.dp,
                                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f),
                                            RoundedCornerShape(12.dp),
                                        ),
                                )
                                Box(
                                    contentAlignment = Alignment.Center,
                                    modifier = Modifier
                                        .align(Alignment.TopEnd)
                                        .padding(4.dp)
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(Color.Black.copy(alpha = 0.72f))
                                        .clickable {
                                            haptics.onSegmentTick()
                                            selectedImageUris = selectedImageUris.filterNot { it == uri }
                                        },
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.Close,
                                        contentDescription = "Xóa ảnh",
                                        tint = Color.White,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            OutlinedTextField(
                value = description,
                onValueChange = { description = it },
                label = { Text("Mô tả chi tiết sự cố hoặc góp ý") },
                placeholder = { Text("Bạn gặp lỗi ở màn hình nào, thao tác ra sao...") },
                minLines = 4,
                maxLines = 8,
                modifier = Modifier.fillMaxWidth(),
            )

            if (!feedbackMessage.isNullOrBlank()) {
                Text(
                    text = feedbackMessage.orEmpty(),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (feedbackIsError) {
                        MaterialTheme.colorScheme.error
                    } else {
                        MaterialTheme.colorScheme.primary
                    },
                )
            }

            Button(
                onClick = {
                    scope.launch {
                        isSendingEmail = true
                        feedbackMessage = null
                        val shareUris = withContext(Dispatchers.IO) {
                            prepareBugReportShareUris(context, selectedImageUris)
                        }
                        val usernameSafe = profile.username.ifBlank { "user" }
                        val subject = "[Meyin Bug Report] - @$usernameSafe - ${Build.MODEL} (Android ${Build.VERSION.RELEASE})"
                        val bodyText = buildString {
                            appendLine("Mô tả sự cố / góp ý:")
                            appendLine(description.trim().ifBlank { "(Chưa nhập mô tả)" })
                            appendLine()
                            appendLine("--- Thông tin chẩn đoán ---")
                            appendLine("Tài khoản: @$usernameSafe")
                            if (currentEmail.isNotBlank()) {
                                appendLine("Email hồ sơ: $currentEmail")
                            }
                            appendLine("Phiên bản app: v${BuildConfig.VERSION_NAME} (${BuildConfig.VERSION_CODE})")
                            appendLine("Thiết bị: ${Build.MANUFACTURER} ${Build.MODEL} (Android ${Build.VERSION.RELEASE})")
                        }

                        val emailIntent = if (shareUris.size > 1) {
                            Intent(Intent.ACTION_SEND_MULTIPLE).apply {
                                type = "image/*"
                                putParcelableArrayListExtra(Intent.EXTRA_STREAM, ArrayList(shareUris))
                            }
                        } else {
                            Intent(Intent.ACTION_SEND).apply {
                                if (shareUris.size == 1) {
                                    type = "image/*"
                                    putExtra(Intent.EXTRA_STREAM, shareUris.first())
                                } else {
                                    type = "text/plain"
                                }
                            }
                        }.apply {
                            putExtra(Intent.EXTRA_EMAIL, arrayOf("lqdoanh2k6@gmail.com"))
                            putExtra(Intent.EXTRA_SUBJECT, subject)
                            putExtra(Intent.EXTRA_TEXT, bodyText)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            if (shareUris.isNotEmpty()) {
                                val clip = ClipData.newUri(context.contentResolver, "BugReportImage", shareUris.first())
                                for (idx in 1 until shareUris.size) {
                                    clip.addItem(ClipData.Item(shareUris[idx]))
                                }
                                clipData = clip
                            }
                        }

                        val launched = runCatching {
                            context.startActivity(Intent.createChooser(emailIntent, "Gửi báo cáo qua Email"))
                        }
                        launched.onFailure {
                            haptics.onPinUnlockError()
                            feedbackMessage = "Không tìm thấy ứng dụng Email trên thiết bị."
                            feedbackIsError = true
                        }
                        isSendingEmail = false
                    }
                },
                enabled = !isSendingEmail,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (isSendingEmail) {
                    MeyinLoadingIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                        color = MaterialTheme.colorScheme.onPrimary,
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                } else {
                    Icon(
                        imageVector = Icons.Default.Email,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                }
                Text("Gửi báo cáo qua Email")
            }

            OutlinedButton(
                onClick = {
                    haptics.onSegmentTick()
                    val tgIntent = Intent(Intent.ACTION_VIEW, Uri.parse("tg://resolve?domain=adsoullink")).apply {
                        addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    }
                    val openedTg = runCatching { context.startActivity(tgIntent) }
                    if (openedTg.isFailure) {
                        val webIntent = Intent(Intent.ACTION_VIEW, Uri.parse("https://t.me/adsoullink")).apply {
                            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                        }
                        runCatching { context.startActivity(webIntent) }.onFailure {
                            feedbackMessage = "Không thể mở Telegram trên thiết bị này."
                            feedbackIsError = true
                        }
                    }
                },
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Default.Send,
                    contentDescription = null,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(modifier = Modifier.width(8.dp))
                Text("Gửi trực tiếp qua Telegram (@adsoullink)")
            }
        }
    }
}

internal fun prepareBugReportShareUris(context: Context, sourceUris: List<Uri>): List<Uri> {
    if (sourceUris.isEmpty()) return emptyList()
    val outDir = File(context.cacheDir, "bug_reports").apply { mkdirs() }
    val authority = "${context.packageName}.fileprovider"
    return sourceUris.mapIndexedNotNull { idx, uri ->
        runCatching {
            val mime = context.contentResolver.getType(uri).orEmpty().lowercase()
            val ext = when {
                mime.contains("png") -> "png"
                mime.contains("webp") -> "webp"
                else -> "jpg"
            }
            val destFile = File(outDir, "bug_${System.currentTimeMillis()}_$idx.$ext")
            context.contentResolver.openInputStream(uri)?.use { input ->
                destFile.outputStream().use { output ->
                    input.copyTo(output)
                }
            }
            if (destFile.exists() && destFile.length() > 0L) {
                FileProvider.getUriForFile(context, authority, destFile)
            } else {
                null
            }
        }.getOrNull()
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ShareProfileBottomSheet(
    profile: UserProfileUiModel,
    engine: SoulLinkEngine,
    imageLoader: coil3.ImageLoader,
    cachedFriends: List<com.soullink.android.ui.model.FriendLocationUiModel> = emptyList(),
    onOpenUserProfile: (String) -> Unit = {},
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberBottomSheetState(
        SheetValue.Hidden,
        setOf(SheetValue.Hidden, SheetValue.Expanded),
    )

    val handle = profile.username.trim().ifBlank { profile.id.trim() }
    val shareLink = "soullink://user/$handle"
    val displayName = profile.displayName.ifBlank { profile.username }.ifBlank { "Người dùng Meyin" }

    val qrBitmap by produceState<Bitmap?>(initialValue = null, shareLink) {
        value = withContext(Dispatchers.Default) {
            runCatching { QrCodeGenerator.renderToBitmap(shareLink, pixelSize = 720) }.getOrNull()
        }
    }

    var isSavingQr by remember { mutableStateOf(false) }
    var feedbackMessage by remember { mutableStateOf<String?>(null) }
    var showSendToFriendSheet by remember { mutableStateOf(false) }
    var showQrScanner by remember { mutableStateOf(false) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
        contentColor = MaterialTheme.colorScheme.onSurface,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(14.dp),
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
                        imageVector = Icons.Default.QrCode2,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = "Chia sẻ trang cá nhân",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                    )
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    TextButton(
                        onClick = {
                            haptics.onSegmentTick()
                            showQrScanner = true
                        },
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.QrCodeScanner,
                            contentDescription = "Quét mã QR",
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(4.dp))
                        Text("Quét mã", style = MaterialTheme.typography.labelMedium)
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "Đóng")
                    }
                }
            }

            // Personal QR Card
            Surface(
                color = Color.White,
                shape = RoundedCornerShape(22.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)),
                tonalElevation = 2.dp,
            ) {
                Column(
                    modifier = Modifier.padding(18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    val resolvedQrBitmap = qrBitmap
                    if (resolvedQrBitmap != null) {
                        Image(
                            bitmap = resolvedQrBitmap.asImageBitmap(),
                            contentDescription = "Mã QR trang cá nhân $displayName",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .size(210.dp)
                                .clip(RoundedCornerShape(12.dp)),
                        )
                    } else {
                        Box(
                            modifier = Modifier.size(210.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            MeyinLoadingIndicator(strokeWidth = 2.dp)
                        }
                    }

                    Text(
                        text = displayName,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = Color(0xFF111827),
                    )
                    Text(
                        text = "@$handle",
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFF4B5563),
                    )
                    Text(
                        text = if (profile.isPrivate) {
                            "Trang cá nhân riêng tư · Quét QR để kết bạn trực tiếp"
                        } else {
                            "Quét mã QR bằng Meyin để mở hồ sơ & kết bạn"
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF6B7280),
                        textAlign = TextAlign.Center,
                    )
                }
            }

            // Save QR Button
            OutlinedButton(
                onClick = {
                    val bmp = qrBitmap ?: return@OutlinedButton
                    if (isSavingQr) return@OutlinedButton
                    haptics.onSegmentTick()
                    scope.launch {
                        isSavingQr = true
                        val saved = withContext(Dispatchers.IO) {
                            runCatching {
                                val baos = ByteArrayOutputStream()
                                bmp.compress(Bitmap.CompressFormat.PNG, 100, baos)
                                saveQrPngToGallery(context, baos.toByteArray(), handle)
                            }
                        }
                        saved.onSuccess {
                            haptics.onPinUnlockSuccess()
                            feedbackMessage = "Đã lưu ảnh mã QR vào Thư viện (Pictures/Meyin)"
                        }.onFailure { err ->
                            haptics.onPinUnlockError()
                            feedbackMessage = err.message ?: "Không thể lưu ảnh mã QR"
                        }
                        isSavingQr = false
                    }
                },
                enabled = qrBitmap != null && !isSavingQr,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (isSavingQr) {
                    MeyinLoadingIndicator(
                        modifier = Modifier.size(16.dp),
                        strokeWidth = 2.dp,
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.Download,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Spacer(modifier = Modifier.width(8.dp))
                Text(if (isSavingQr) "Đang lưu ảnh QR..." else "Lưu ảnh QR")
            }

            // Account Link Card
            Surface(
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.6f),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(12.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Text(
                        text = "Đường link tài khoản cá nhân",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Text(
                        text = shareLink,
                        style = MaterialTheme.typography.bodyMedium,
                        fontFamily = FontFamily.Monospace,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedButton(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Meyin Profile Link", shareLink))
                        haptics.onPinUnlockSuccess()
                        feedbackMessage = "Đã sao chép liên kết: $shareLink"
                    },
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        imageVector = Icons.Default.ContentCopy,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Sao chép liên kết", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }

                    Button(
                        onClick = {
                            haptics.onSegmentTick()
                            val sendIntent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(
                                    Intent.EXTRA_TEXT,
                                    "Kết nối với $displayName trên Meyin: $shareLink",
                                )
                            }
                            context.startActivity(
                                Intent.createChooser(sendIntent, "Chia sẻ trang cá nhân Meyin"),
                            )
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Share,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Chia sẻ khác", maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }

                Button(
                    onClick = {
                        haptics.onSegmentTick()
                        showSendToFriendSheet = true
                    },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Icon(
                        imageVector = Icons.Default.Send,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Text("Gửi qua tin nhắn cho Bạn bè")
                }

                feedbackMessage?.takeIf { it.isNotBlank() }?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }

        if (showSendToFriendSheet) {
            SharePostToFriendsBottomSheet(
                titleText = "Gửi trang cá nhân qua Chat",
                previewLabel = "👤 $displayName (@$handle)\n$shareLink",
                engine = engine,
                imageLoader = imageLoader,
                cachedFriends = cachedFriends,
                onSendToFriend = { friend ->
                    withContext(Dispatchers.IO) {
                        runCatching {
                            engine.sendDirectMessage(
                                peerId = friend.userId,
                                messageType = "TEXT",
                                content = "👤 Xem trang cá nhân của $displayName (@$handle): $shareLink",
                                imageUrls = emptyList(),
                                videoUrl = null,
                                videoThumbnailMediaId = null,
                                replyToId = null,
                                replyPreview = null,
                            )
                            Unit
                        }
                    }
                },
                onDismiss = { showSendToFriendSheet = false },
            )
        }

        if (showQrScanner) {
            QrScannerDialog(
                engine = engine,
                onDismiss = { showQrScanner = false },
                onUserResolved = { resolvedUserId ->
                    showQrScanner = false
                    onDismiss()
                    onOpenUserProfile(resolvedUserId)
                },
            )
        }
    }

internal fun saveQrPngToGallery(context: Context, pngBytes: ByteArray, handle: String) {
    val safeHandle = handle.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "profile" }
    val filename = "Meyin_QR_${safeHandle}_${System.currentTimeMillis()}.png"
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, filename)
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/Meyin")
        put(MediaStore.Images.Media.IS_PENDING, 1)
    }

    val resolver = context.contentResolver
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        ?: error("Không thể tạo tệp ảnh QR trong Thư viện")

    try {
        resolver.openOutputStream(uri)?.use { stream ->
            stream.write(pngBytes)
            stream.flush()
        } ?: error("Không thể ghi dữ liệu ảnh QR")
        values.clear()
        values.put(MediaStore.Images.Media.IS_PENDING, 0)
        resolver.update(uri, values, null, null)
    } catch (e: Exception) {
        resolver.delete(uri, null, null)
        throw e
    }
}


@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun AccountSwitcherModalBottomSheet(
    engine: SoulLinkEngine,
    profile: UserProfileUiModel,
    imageLoader: coil3.ImageLoader,
    onDismiss: () -> Unit,
    onSwitchSessionRequested: () -> Unit,
) {
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            SavedAccountSwitcherCard(
                engine = engine,
                profile = profile,
                imageLoader = imageLoader,
                onSwitchSessionRequested = onSwitchSessionRequested,
            )
        }
    }
}

@Composable
internal fun SavedAccountSwitcherCard(
    engine: SoulLinkEngine,
    profile: UserProfileUiModel,
    imageLoader: coil3.ImageLoader = LocalSoulLinkImageLoader.current,
    onSwitchSessionRequested: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()
    var savedSlots by remember(profile.id, profile.username) {
        mutableStateOf(SavedAccountSlotsStore.loadSlots(context))
    }
    var statusMessage by remember { mutableStateOf<String?>(null) }
    var isSwitching by remember { mutableStateOf(false) }

    LaunchedEffect(profile.id, profile.username, profile.displayName, profile.avatarUrl, profile.isVerifiedRealUser) {
        if (profile.id.isNotBlank() || profile.username.isNotBlank()) {
            val (token, refreshToken) = withContext(Dispatchers.IO) {
                val access = runCatching {
                    engine.getMediaAuthHeaders("/api/v1/users/me")
                        .authorization
                        .removePrefix("Bearer ")
                        .trim()
                }.getOrDefault("")
                val refresh = runCatching { engine.getCurrentRefreshToken().orEmpty() }.getOrDefault("")
                access to refresh
            }
            savedSlots = SavedAccountSlotsStore.saveCurrentAccount(
                context = context,
                slot = SavedAccountSlot(
                    userId = profile.id,
                    handle = profile.username,
                    displayName = profile.displayName.ifBlank { profile.username },
                    avatarUrl = profile.avatarUrl,
                    token = token,
                    refreshToken = refreshToken,
                    isVerifiedCccd = profile.isVerifiedRealUser,
                ),
            )
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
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
                        imageVector = Icons.Default.Person,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Text(
                        text = "Tài khoản trên thiết bị (${savedSlots.size}/$MAX_SAVED_DEVICE_ACCOUNTS)",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                    )
                }
            }

            Text(
                text = "Lưu tối đa 3 phiên tài khoản trên máy để chuyển đổi qua lại 1 chạm không cần gõ lại mật khẩu.",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            savedSlots.forEach { slot ->
                val isCurrent = (profile.id.isNotBlank() && slot.userId.equals(profile.id, ignoreCase = true)) ||
                    (profile.username.isNotBlank() && slot.handle.equals(profile.username, ignoreCase = true))
                Surface(
                    color = if (isCurrent) {
                        MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHigh
                    },
                    shape = RoundedCornerShape(16.dp),
                    border = BorderStroke(
                        width = if (isCurrent) 1.5.dp else 1.dp,
                        color = if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ),
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(16.dp))
                        .clickable(enabled = !isCurrent && !isSwitching) {
                            haptics.onSegmentTick()
                            isSwitching = true
                            scope.launch {
                                SavedAccountSlotsStore.markPendingSwitch(context, slot)
                                BiometricKeyManager.saveAccount(
                                    context,
                                    BiometricAccountEntry(
                                        username = slot.handle,
                                        displayName = slot.displayName,
                                        avatarUrl = slot.avatarUrl,
                                    ),
                                )
                                onSwitchSessionRequested()
                            }
                        },
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        FeedAuthorAvatar(
                            avatarUrl = slot.avatarUrl,
                            displayName = slot.displayName,
                            imageLoader = imageLoader,
                            sizeDp = 40,
                        )
                        Column(modifier = Modifier.weight(1f)) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                            ) {
                                Text(
                                    text = slot.displayName,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f, fill = false),
                                )
                                if (slot.isVerifiedCccd) {
                                    VerifiedRealUserBadge(compact = true)
                                }
                            }
                            Text(
                                text = "@${slot.handle}" + if (isCurrent) " · Đang sử dụng" else " · Chạm để chuyển",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (isCurrent) {
                                    MaterialTheme.colorScheme.primary
                                } else {
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                },
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }

                        if (!isCurrent) {
                            IconButton(
                                onClick = {
                                    haptics.onSegmentTick()
                                    BiometricKeyManager.deleteKeyAndAccount(context, slot.handle)
                                    savedSlots = SavedAccountSlotsStore.removeSlot(
                                        context = context,
                                        userId = slot.userId,
                                        handle = slot.handle,
                                    )
                                    statusMessage = "Đã xóa @${slot.handle} khỏi thiết bị."
                                },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Close,
                                    contentDescription = "Xóa tài khoản khỏi máy",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        } else {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "Đang dùng",
                                tint = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }
            }

            val canAddMore = savedSlots.size < MAX_SAVED_DEVICE_ACCOUNTS
            OutlinedButton(
                onClick = {
                    if (!canAddMore || isSwitching) return@OutlinedButton
                    haptics.onSegmentTick()
                    SavedAccountSlotsStore.markPendingSwitch(context, null)
                    onSwitchSessionRequested()
                },
                enabled = canAddMore && !isSwitching,
                border = BorderStroke(
                    width = 1.5.dp,
                    color = if (canAddMore) MaterialTheme.colorScheme.outline else MaterialTheme.colorScheme.outlineVariant,
                ),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Default.Add,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = if (canAddMore) {
                        "Thêm tài khoản (${savedSlots.size}/$MAX_SAVED_DEVICE_ACCOUNTS)"
                    } else {
                        "Đã đạt giới hạn 3/3 tài khoản"
                    },
                )
            }

            if (!canAddMore) {
                Text(
                    text = "Thiết bị đã lưu tối đa 3/3 tài khoản. Hãy bấm nút X để xóa bớt trước khi thêm tài khoản mới.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.error,
                )
            }

            statusMessage?.takeIf { it.isNotBlank() }?.let { msg ->
                Text(
                    text = msg,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}
