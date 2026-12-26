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

@Composable
internal fun AppInfoDialog(
    engine: SoulLinkEngine,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()
    var isCheckingUpdate by remember { mutableStateOf(false) }
    var updateStatusText by remember { mutableStateOf<String?>(null) }
    var updateErrorText by remember { mutableStateOf<String?>(null) }
    var availableUpdateUrl by remember { mutableStateOf<String?>(null) }
    var lastCheckMs by remember { mutableLongStateOf(0L) }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surfaceContainer,
        title = null,
        text = {
            Column(
                modifier = Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                DoffZuckRefreshIndicator(
                    size = 56.dp,
                    isRefreshing = isCheckingUpdate,
                )
                Text(
                    text = "Meyin",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface,
                )
                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 14.dp, vertical = 12.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Phiên bản",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "v${BuildConfig.VERSION_NAME}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Text(
                                text = "Mã build",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "${BuildConfig.VERSION_CODE}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface,
                            )
                        }
                    }
                }

                if (!updateStatusText.isNullOrBlank()) {
                    Text(
                        text = updateStatusText.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }
                if (!updateErrorText.isNullOrBlank()) {
                    Text(
                        text = updateErrorText.orEmpty(),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.error,
                    )
                }

                val downloadUrl = availableUpdateUrl
                if (!downloadUrl.isNullOrBlank()) {
                    Button(
                        onClick = {
                            haptics.onSegmentTick()
                            if (!isAllowedUpdateUrl(downloadUrl)) {
                                updateErrorText = "Đường dẫn cập nhật không hợp lệ."
                                return@Button
                            }
                            runCatching {
                                val intent = Intent(Intent.ACTION_VIEW, Uri.parse(downloadUrl)).apply {
                                    addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                }
                                context.startActivity(intent)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Download,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Tải bản cập nhật mới")
                    }
                } else {
                    OutlinedButton(
                        enabled = !isCheckingUpdate,
                        onClick = {
                            val now = System.currentTimeMillis()
                            if (isCheckingUpdate || now - lastCheckMs < 600L) return@OutlinedButton
                            lastCheckMs = now
                            haptics.onSegmentTick()
                            scope.launch {
                                isCheckingUpdate = true
                                updateStatusText = null
                                updateErrorText = null
                                val res = withContext(Dispatchers.IO) {
                                    runCatching { engine.fetchAppVersionPolicy() }
                                }
                                isCheckingUpdate = false
                                res.onSuccess { policy ->
                                    if (policy.latestVersionCode > BuildConfig.VERSION_CODE) {
                                        updateStatusText =
                                            "Đã có phiên bản mới (Build ${policy.latestVersionCode})."
                                        availableUpdateUrl = policy.updateUrl.trim().ifEmpty {
                                            "https://api.duanlqd.tech/download/SoulLink-Share.apk"
                                        }
                                    } else {
                                        updateStatusText = "Bạn đang dùng phiên bản mới nhất."
                                        availableUpdateUrl = null
                                    }
                                }.onFailure { err ->
                                    updateErrorText = err.message
                                        ?: "Không thể kiểm tra cập nhật lúc này"
                                }
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        if (isCheckingUpdate) {
                            MeyinLoadingIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("Đang kiểm tra...")
                        } else {
                            Text("Kiểm tra cập nhật")
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Đóng")
            }
        },
    )
}


@Composable
internal fun ActiveDevicesDialog(
    engine: SoulLinkEngine,
    onDismiss: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var loading by remember { mutableStateOf(true) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var sessions by remember { mutableStateOf<List<uniffi.soullink_core.ActiveSessionItemDto>>(emptyList()) }
    var revokingId by remember { mutableStateOf<String?>(null) }

    fun loadSessions() {
        scope.launch {
            loading = true
            errorMessage = null
            runCatching {
                withContext(Dispatchers.IO) { engine.listSessions() }
            }.onSuccess { list ->
                sessions = list
            }.onFailure { err ->
                errorMessage = err.message?.takeIf { it.isNotBlank() }
                    ?: "Không thể tải danh sách thiết bị đang đăng nhập."
            }
            loading = false
        }
    }

    LaunchedEffect(engine) {
        loadSessions()
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                text = "Thiết bị đang đăng nhập (${sessions.size})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(max = 360.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                when {
                    loading -> {
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 16.dp),
                            horizontalArrangement = Arrangement.Center,
                        ) {
                            MeyinLoadingIndicator(modifier = Modifier.size(28.dp))
                        }
                    }
                    errorMessage != null -> {
                        Text(
                            text = errorMessage.orEmpty(),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    sessions.isEmpty() -> {
                        Text(
                            text = "Chưa ghi nhận thiết bị nào đang hoạt động.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    else -> {
                        sessions.forEach { item ->
                            val lastActiveLabel = remember(item.lastActiveAt) {
                                runCatching {
                                    val instant = java.time.Instant.parse(item.lastActiveAt)
                                    SESSION_LAST_ACTIVE_FORMATTER
                                        .withZone(java.time.ZoneId.systemDefault())
                                        .format(instant)
                                }.getOrDefault(item.lastActiveAt)
                            }
                            Surface(
                                shape = RoundedCornerShape(14.dp),
                                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Column(
                                    modifier = Modifier.padding(12.dp),
                                    verticalArrangement = Arrangement.spacedBy(4.dp),
                                ) {
                                    Row(
                                        modifier = Modifier.fillMaxWidth(),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Text(
                                            text = item.deviceModel.ifBlank { "Thiết bị không rõ" },
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            modifier = Modifier.weight(1f),
                                        )
                                        if (item.isCurrent) {
                                            Text(
                                                text = "Máy này",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.Bold,
                                                color = MaterialTheme.colorScheme.primary,
                                            )
                                        }
                                    }
                                    Text(
                                        text = "${item.platform.uppercase()} · IP: ${item.ipAddress.ifBlank { "Không rõ" }}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    Text(
                                        text = "Hoạt động: $lastActiveLabel",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    )
                                    if (!item.isCurrent) {
                                        TextButton(
                                            onClick = {
                                                scope.launch {
                                                    revokingId = item.id
                                                    runCatching {
                                                        withContext(Dispatchers.IO) {
                                                            engine.revokeSession(item.id)
                                                        }
                                                    }.onSuccess {
                                                        loadSessions()
                                                    }.onFailure { err ->
                                                        errorMessage = err.message ?: "Không thể đăng xuất thiết bị."
                                                    }
                                                    revokingId = null
                                                }
                                            },
                                            enabled = revokingId != item.id,
                                            contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp),
                                        ) {
                                            Text(
                                                text = if (revokingId == item.id) "Đang đăng xuất..." else "Đăng xuất thiết bị này",
                                                color = MaterialTheme.colorScheme.error,
                                                style = MaterialTheme.typography.labelMedium,
                                            )
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Đóng")
            }
        },
        dismissButton = {
            TextButton(onClick = { loadSessions() }, enabled = !loading) {
                Text("Làm mới")
            }
        },
    )
}

@OptIn(ExperimentalMaterial3Api::class)

@Composable
internal fun SecurityActionRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    subtitle: String = "",
    actionLabel: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .iosPress(
                scaleDown = IosPressScale.BUTTON,
                enabled = enabled,
                onClick = onClick,
            )
            .padding(vertical = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .size(34.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.65f)),
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(18.dp),
            )
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
            )
            if (subtitle.isNotBlank()) {
                Text(
                    text = subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        val buttonBg = if (enabled) {
            MaterialTheme.colorScheme.surfaceVariant
        } else {
            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f)
        }
        val buttonBorder = MaterialTheme.colorScheme.outline
        val buttonContent = if (enabled) {
            MaterialTheme.colorScheme.onSurface
        } else {
            MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f)
        }
        OutlinedButton(
            onClick = onClick,
            enabled = enabled,
            colors = ButtonDefaults.outlinedButtonColors(
                containerColor = buttonBg,
                contentColor = buttonContent,
                disabledContainerColor = buttonBg,
                disabledContentColor = buttonContent,
            ),
            border = BorderStroke(1.dp, buttonBorder),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 4.dp),
            modifier = Modifier.height(32.dp),
        ) {
            Text(
                text = actionLabel,
                style = MaterialTheme.typography.labelMedium,
                color = buttonContent,
            )
        }
    }
}

@Composable
internal fun ChangePasswordDialog(
    engine: SoulLinkEngine,
    onDismiss: () -> Unit,
    onPasswordChanged: () -> Unit,
) {
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()

    val currentPasswordState = rememberTextFieldState()
    val newPasswordState = rememberTextFieldState()
    val confirmPasswordState = rememberTextFieldState()
    var isSubmitting by remember { mutableStateOf(false) }
    var diagnosticError by remember { mutableStateOf<AppDiagnosticError?>(null) }

    Dialog(onDismissRequest = { if (!isSubmitting) onDismiss() }) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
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
                            imageVector = Icons.Default.Password,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "Đổi mật khẩu tài khoản",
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

                OutlinedSecureTextField(
                    state = currentPasswordState,
                    label = { Text("Mật khẩu hiện tại") },
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedSecureTextField(
                    state = newPasswordState,
                    label = { Text("Mật khẩu mới (tối thiểu 8 ký tự)") },
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedSecureTextField(
                    state = confirmPasswordState,
                    label = { Text("Xác nhận mật khẩu mới") },
                    modifier = Modifier.fillMaxWidth(),
                )

                InlineErrorDiagnosticText(
                    error = diagnosticError,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        enabled = !isSubmitting,
                    ) {
                        Text("Hủy")
                    }
                    Button(
                        onClick = {
                            val currentPassword = currentPasswordState.text.toString()
                            val newPassword = newPasswordState.text.toString()
                            val confirmPassword = confirmPasswordState.text.toString()
                            if (currentPassword.isBlank()) {
                                haptics.onPinUnlockError()
                                diagnosticError = diagnosticError(
                                    featureName = "Profile_ChangePassword",
                                    reason = "ValidationError (Empty Current Password)",
                                    endpointOrSource = "ChangePasswordDialog",
                                    rawDetail = "Vui lòng nhập mật khẩu hiện tại",
                                )
                                return@Button
                            }
                            if (newPassword.length < 8) {
                                haptics.onPinUnlockError()
                                diagnosticError = diagnosticError(
                                    featureName = "Profile_ChangePassword",
                                    reason = "ValidationError (Weak Password)",
                                    endpointOrSource = "ChangePasswordDialog",
                                    rawDetail = "Mật khẩu mới phải có tối thiểu 8 ký tự",
                                )
                                return@Button
                            }
                            if (newPassword != confirmPassword) {
                                haptics.onPinUnlockError()
                                diagnosticError = diagnosticError(
                                    featureName = "Profile_ChangePassword",
                                    reason = "ValidationError (Password Mismatch)",
                                    endpointOrSource = "ChangePasswordDialog",
                                    rawDetail = "Mật khẩu mới và xác nhận mật khẩu không khớp",
                                )
                                return@Button
                            }
                            if (newPassword == currentPassword) {
                                haptics.onPinUnlockError()
                                diagnosticError = diagnosticError(
                                    featureName = "Profile_ChangePassword",
                                    reason = "ValidationError (Same Password)",
                                    endpointOrSource = "ChangePasswordDialog",
                                    rawDetail = "Mật khẩu mới phải khác mật khẩu hiện tại",
                                )
                                return@Button
                            }

                            isSubmitting = true
                            diagnosticError = null
                            scope.launch {
                                val res = withContext(Dispatchers.IO) {
                                    runCatching { engine.changePassword(currentPassword, newPassword) }
                                }
                                isSubmitting = false
                                res.onSuccess {
                                    haptics.onPinUnlockSuccess()
                                    onPasswordChanged()
                                }.onFailure { err ->
                                    haptics.onPinUnlockError()
                                    val baseUrl = withContext(Dispatchers.IO) {
                                        runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                                    }
                                    diagnosticError = err.toDiagnosticError(
                                        featureName = "Profile_ChangePassword",
                                        endpointOrSource = "$baseUrl/api/v1/users/change-password",
                                    )
                                }
                            }
                        },
                        enabled = !isSubmitting,
                    ) {
                        if (isSubmitting) {
                            MeyinLoadingIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text("Cập nhật mật khẩu")
                    }
                }
            }
        }
    }
}

@Composable
internal fun E2eeKeyManagementDialog(
    engine: SoulLinkEngine,
    status: CoreStatusDto,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()
    val fingerprint = remember(engine) { engine.getE2eeKeyFingerprint() }
    var backupBase64 by remember { mutableStateOf("") }
    var importBase64 by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf<String?>(null) }
    var diagnosticError by remember { mutableStateOf<AppDiagnosticError?>(null) }
    var showCreatePinSheet by remember { mutableStateOf(false) }
    var showRestorePinDialog by remember { mutableStateOf(false) }
    var isExportingBackup by remember { mutableStateOf(false) }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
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
                            imageVector = Icons.Default.Key,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "Quản lý & Sao lưu khóa E2EE",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "Đóng")
                    }
                }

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
                            text = "Fingerprint SHA-256 (X25519):",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                            text = fingerprint,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Text(
                            text = "Public Key (Base64): ${status.publicKeyX25519}",
                            style = MaterialTheme.typography.labelSmall,
                            fontFamily = FontFamily.Monospace,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick = {
                            haptics.onSegmentTick()
                            showCreatePinSheet = true
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Sao lưu PIN 6 số", style = MaterialTheme.typography.labelSmall)
                    }
                    OutlinedButton(
                        onClick = {
                            haptics.onSegmentTick()
                            showRestorePinDialog = true
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Khôi phục PIN", style = MaterialTheme.typography.labelSmall)
                    }
                }

                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(
                        onClick = {
                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("E2EE Fingerprint", fingerprint))
                            haptics.onPinUnlockSuccess()
                            diagnosticError = null
                            feedback = "Đã sao chép Fingerprint SHA-256"
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text("Copy Fingerprint", style = MaterialTheme.typography.labelSmall)
                    }
                    Button(
                        enabled = !isExportingBackup,
                        onClick = {
                            if (isExportingBackup) return@Button
                            isExportingBackup = true
                            scope.launch {
                                try {
                                    val result = withContext(Dispatchers.IO) {
                                        runCatching { engine.exportE2eeKeyBackup() }
                                    }
                                    result
                                        .onSuccess { exported ->
                                            backupBase64 = exported
                                            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                            val clip = ClipData.newPlainText("Meyin E2EE Backup", exported)
                                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                                                clip.description.extras = PersistableBundle().apply {
                                                    putBoolean(ClipDescription.EXTRA_IS_SENSITIVE, true)
                                                }
                                            }
                                            cm.setPrimaryClip(clip)
                                            haptics.onPinUnlockSuccess()
                                            diagnosticError = null
                                            feedback = "Đã xuất & sao chép bản sao lưu khóa Base64 vào Clipboard"
                                        }
                                        .onFailure { err ->
                                            haptics.onPinUnlockError()
                                            feedback = null
                                            diagnosticError = err.toDiagnosticError(
                                                featureName = "Profile_E2EE_Backup",
                                                endpointOrSource = "engine.exportE2eeKeyBackup",
                                            )
                                        }
                                } finally {
                                    isExportingBackup = false
                                }
                            }
                        },
                        modifier = Modifier.weight(1f),
                    ) {
                        Text(
                            if (isExportingBackup) "Đang xuất..." else "Sao lưu Base64",
                            style = MaterialTheme.typography.labelSmall,
                        )
                    }
                }

                if (backupBase64.isNotBlank()) {
                    OutlinedTextField(
                        value = backupBase64,
                        onValueChange = {},
                        readOnly = true,
                        label = { Text("Bản sao lưu Khóa E2EE (Base64)") },
                        maxLines = 2,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }

                OutlinedTextField(
                    value = importBase64,
                    onValueChange = { importBase64 = it },
                    label = { Text("Khôi phục từ chuỗi sao lưu Base64") },
                    placeholder = { Text("Dán chuỗi Base64 đã sao lưu...") },
                    maxLines = 2,
                    modifier = Modifier.fillMaxWidth(),
                )

                InlineErrorDiagnosticText(
                    error = diagnosticError,
                    modifier = Modifier.fillMaxWidth(),
                )

                feedback?.takeIf { it.isNotBlank() }?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.primary,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                ) {
                    OutlinedButton(onClick = onDismiss) {
                        Text("Đóng")
                    }
                    Button(
                        onClick = {
                            runCatching { engine.importE2eeKeyBackup(importBase64) }
                                .onSuccess { pubKey ->
                                    haptics.onPinUnlockSuccess()
                                    diagnosticError = null
                                    feedback = "Khôi phục khóa thành công! Public Key: ${pubKey.take(18)}..."
                                    importBase64 = ""
                                    scope.launch(Dispatchers.IO) {
                                        runCatching { engine.syncE2eePublicKey() }
                                    }
                                }
                                .onFailure { err ->
                                    haptics.onPinUnlockError()
                                    feedback = null
                                    diagnosticError = err.toDiagnosticError(
                                        featureName = "Profile_E2EE_Restore",
                                        endpointOrSource = "engine.importE2eeKeyBackup",
                                    )
                                }
                        },
                        enabled = importBase64.isNotBlank(),
                    ) {
                        Text("Khôi phục khóa")
                    }
                }
            }
        }
    }

    if (showCreatePinSheet) {
        CreateE2eePinBackupSheet(
            engine = engine,
            onDismiss = { showCreatePinSheet = false },
            onBackupSuccess = {
                showCreatePinSheet = false
                diagnosticError = null
                feedback = "Đã mã hóa & sao lưu khóa E2EE bằng mã PIN 6 số lên đám mây."
            },
        )
    }

    if (showRestorePinDialog) {
        RestoreE2eePinBackupDialog(
            engine = engine,
            onDismissSkip = { showRestorePinDialog = false },
            onRestored = { pubKey ->
                showRestorePinDialog = false
                diagnosticError = null
                feedback = "Khôi phục khóa bằng PIN thành công! Public Key: ${pubKey.take(18)}..."
            },
        )
    }
}

@Composable
fun ServerUrlConfigDialog(
    engine: SoulLinkEngine,
    currentUrl: String,
    onDismiss: () -> Unit,
    onUrlSaved: (String) -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val scope = rememberCoroutineScope()
    var urlInput by remember(currentUrl) {
        mutableStateOf(com.soullink.android.ui.preferences.SoulLinkPreferences.normalizeServerUrlOrDefault(currentUrl))
    }
    var diagnosticError by remember { mutableStateOf<AppDiagnosticError?>(null) }

    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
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
                            imageVector = Icons.Default.Cloud,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "Cấu hình Server URL động",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "Đóng")
                    }
                }

                Text(
                    text = "Đổi địa chỉ máy chủ Backend Axum / Cloudflare Tunnel ngay trong phiên làm việc.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    label = { Text("Backend Server URL") },
                    placeholder = { Text(SoulLinkPreferences.DEFAULT_BACKEND_URL) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                @OptIn(ExperimentalLayoutApi::class)
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    FilterChip(
                        selected = urlInput.trim() == SoulLinkPreferences.DEFAULT_BACKEND_URL,
                        onClick = {
                            haptics.onSegmentTick()
                            urlInput = SoulLinkPreferences.DEFAULT_BACKEND_URL
                        },
                        label = { Text("Production (api.duanlqd.tech)") },
                    )
                }

                InlineErrorDiagnosticText(
                    error = diagnosticError,
                    modifier = Modifier.fillMaxWidth(),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                ) {
                    OutlinedButton(onClick = onDismiss) {
                        Text("Hủy")
                    }
                    Button(
                        onClick = {
                            val clean = urlInput.trim().trimEnd('/')
                            runCatching { engine.setApiBaseUrl(clean) }
                                .onSuccess {
                                    SoulLinkPreferences.setCustomServerUrl(context, clean)
                                    scope.launch(Dispatchers.IO) {
                                        runCatching { engine.syncServerClock() }
                                    }
                                    haptics.onPinUnlockSuccess()
                                    onUrlSaved(clean)
                                }
                                .onFailure { err ->
                                    haptics.onPinUnlockError()
                                    diagnosticError = err.toDiagnosticError(
                                        featureName = "Profile_ServerUrl",
                                        endpointOrSource = clean,
                                    )
                                }
                        },
                        enabled = urlInput.isNotBlank(),
                    ) {
                        Icon(
                            imageVector = Icons.Default.CheckCircle,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Lưu URL")
                    }
                }
            }
        }
    }
}

@Composable
internal fun DataQualityPreferenceDialog(
    selectedPreference: DataQualityPreference,
    networkStatus: com.soullink.android.ui.media.NetworkStatus,
    onSelectPreference: (DataQualityPreference) -> Unit,
    onRetestSpeed: () -> Unit,
    onDismiss: () -> Unit,
) {
    Dialog(onDismissRequest = onDismiss) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerHigh),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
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
                            imageVector = Icons.Default.Tune,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "Chất lượng dữ liệu / Hiển thị",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "Đóng")
                    }
                }

                DataQualityPreference.entries.forEach { option ->
                    val isSelected = selectedPreference == option
                    Surface(
                        color = if (isSelected) {
                            MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f)
                        } else {
                            MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)
                        },
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(
                            1.dp,
                            if (isSelected) {
                                MaterialTheme.colorScheme.primary.copy(alpha = 0.65f)
                            } else {
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)
                            },
                        ),
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(16.dp))
                            .clickable { onSelectPreference(option) },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.Top,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            RadioButton(
                                selected = isSelected,
                                onClick = { onSelectPreference(option) },
                            )
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .padding(top = 6.dp),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = option.titleVi,
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                )
                                Text(
                                    text = option.descriptionVi,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        }
                    }
                }

                IosDivider()

                Surface(
                    color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = networkStatus.detailedStatusLineVi(),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        OutlinedButton(
                            onClick = onRetestSpeed,
                            enabled = !networkStatus.isTestingSpeed,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                            modifier = Modifier.height(30.dp),
                        ) {
                            if (networkStatus.isTestingSpeed) {
                                MeyinLoadingIndicator(
                                    modifier = Modifier.size(13.dp),
                                    strokeWidth = 1.8.dp,
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Đang đo...", style = MaterialTheme.typography.labelSmall)
                            } else {
                                Text("Kiểm tra lại", style = MaterialTheme.typography.labelSmall)
                            }
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                ) {
                    Button(onClick = onDismiss) {
                        Text("Xong")
                    }
                }
            }
        }
    }
}
