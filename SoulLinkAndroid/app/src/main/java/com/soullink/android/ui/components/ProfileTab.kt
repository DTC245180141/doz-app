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

private val HANDLE_COOLDOWN_FORMATTER: java.time.format.DateTimeFormatter =
    java.time.format.DateTimeFormatter.ofPattern("HH:mm 'ngày' dd/MM/yyyy")

private val VIETNAM_ZONE_ID: java.time.ZoneId = java.time.ZoneId.of("Asia/Ho_Chi_Minh")

private val UNLOCK_AT_BRACKET_REGEX = Regex("\\[unlock_at=([^\\]]+)]")
private val ISO_TIMESTAMP_FALLBACK_REGEX = Regex("(\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(?:\\.\\d+)?(?:Z|[+-]\\d{2}:\\d{2}))")

private fun formatHandleCooldownVietnamTime(isoRaw: String?): String? {
    val clean = isoRaw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
    return runCatching {
        java.time.OffsetDateTime.parse(clean)
            .atZoneSameInstant(VIETNAM_ZONE_ID)
            .format(HANDLE_COOLDOWN_FORMATTER)
    }.getOrElse {
        runCatching {
            Instant.parse(clean)
                .atZone(VIETNAM_ZONE_ID)
                .format(HANDLE_COOLDOWN_FORMATTER)
        }.getOrNull()
    }
}

private fun parseHandleUpdateError(err: Throwable): Pair<String, String?> {
    val apiErr = err as? uniffi.soullink_core.SoulLinkException.Api
    val code = apiErr?.code.orEmpty()
    val rawDetail = apiErr?.detail?.takeIf { it.isNotBlank() } ?: err.message.orEmpty()

    val unlockIso = UNLOCK_AT_BRACKET_REGEX.find(rawDetail)?.groupValues?.getOrNull(1)?.trim()
        ?: ISO_TIMESTAMP_FALLBACK_REGEX.find(rawDetail)?.groupValues?.getOrNull(1)?.trim()
    val formattedVnTime = formatHandleCooldownVietnamTime(unlockIso)

    if (code.equals("SENSITIVE_ACTION_COOLDOWN", ignoreCase = true) ||
        rawDetail.contains("SENSITIVE_ACTION_COOLDOWN", ignoreCase = true) ||
        rawDetail.contains("đóng băng 7 ngày", ignoreCase = true)
    ) {
        val msg = if (formattedVnTime != null) {
            "Tài khoản đang trong thời gian bảo vệ 7 ngày do đăng nhập từ thiết bị mới. Bạn có thể đổi @handle lại vào $formattedVnTime (giờ Việt Nam)."
        } else {
            "Tài khoản đang trong thời gian bảo vệ 7 ngày do đăng nhập từ thiết bị mới. Vui lòng thử lại sau."
        }
        return msg to unlockIso
    }

    if (code.equals("ERR_HANDLE_COOLDOWN", ignoreCase = true) ||
        rawDetail.contains("ERR_HANDLE_COOLDOWN", ignoreCase = true) ||
        rawDetail.contains("7 ngày một lần", ignoreCase = true)
    ) {
        val msg = if (formattedVnTime != null) {
            "Bạn chỉ có thể đổi @handle 7 ngày một lần. Có thể đổi lại vào $formattedVnTime (giờ Việt Nam)."
        } else {
            "Bạn chỉ có thể đổi @handle 7 ngày một lần. Vui lòng thử lại sau."
        }
        return msg to unlockIso
    }

    val cleaned = rawDetail
        .replace(UNLOCK_AT_BRACKET_REGEX, "")
        .replace(Regex("^API error \\([^)]*\\):\\s*", RegexOption.IGNORE_CASE), "")
        .replace(Regex("^HTTP \\d{3}[^:]*:\\s*", RegexOption.IGNORE_CASE), "")
        .trim()
        .ifBlank { "Không thể cập nhật @handle. Vui lòng thử lại." }
    return cleaned to null
}

private val SESSION_LAST_ACTIVE_FORMATTER: java.time.format.DateTimeFormatter =
    java.time.format.DateTimeFormatter.ofPattern("HH:mm · dd/MM/yyyy")

private fun PinAutoLockTimeout.displayLabel(): String = when (this) {
    PinAutoLockTimeout.IMMEDIATE -> "Khóa ngay"
    PinAutoLockTimeout.ONE_MINUTE -> "Sau 1 phút"
    PinAutoLockTimeout.FIVE_MINUTES -> "Sau 5 phút"
}

private const val MAX_SAVED_DEVICE_ACCOUNTS = 3

internal data class SavedAccountSlot(
    val userId: String,
    val handle: String,
    val displayName: String,
    val avatarUrl: String?,
    val token: String,
    val refreshToken: String = "",
    val isVerifiedCccd: Boolean,
    val lastUsedAtMs: Long = System.currentTimeMillis(),
)

internal object SavedAccountSlotsStore {
    private const val PREFS_NAME = "soullink_saved_accounts"
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEYSTORE_ALIAS = "soullink_saved_accounts_aes_key"
    private const val AES_GCM_TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_IV_LENGTH_BYTES = 12
    private const val GCM_TAG_LENGTH_BITS = 128
    private const val KEY_SLOTS_JSON = "saved_account_slots"
    private const val KEY_PENDING_SWITCH_HANDLE = "pending_switch_handle"
    private const val KEY_PENDING_SWITCH_TOKEN = "pending_switch_token"

    private fun getPrefs(context: Context): SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getKey(KEYSTORE_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        keyGenerator.init(
            KeyGenParameterSpec.Builder(
                KEYSTORE_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return keyGenerator.generateKey()
    }

    private fun encryptValue(plainText: String): String? = runCatching {
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
        val iv = cipher.iv
        val cipherBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + cipherBytes.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(cipherBytes, 0, combined, iv.size, cipherBytes.size)
        Base64.encodeToString(combined, Base64.NO_WRAP)
    }.getOrNull()

    private fun decryptValue(encoded: String): String? = runCatching {
        val combined = Base64.decode(encoded, Base64.NO_WRAP)
        if (combined.size <= GCM_IV_LENGTH_BYTES) return null
        val iv = combined.copyOfRange(0, GCM_IV_LENGTH_BYTES)
        val cipherBytes = combined.copyOfRange(GCM_IV_LENGTH_BYTES, combined.size)
        val cipher = Cipher.getInstance(AES_GCM_TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv))
        String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
    }.getOrNull()

    fun loadSlots(context: Context): List<SavedAccountSlot> {
        val stored = getPrefs(context).getString(KEY_SLOTS_JSON, null)?.takeIf { it.isNotBlank() }
            ?: return emptyList()
        val raw = decryptValue(stored)?.takeIf { it.isNotBlank() }
            ?: return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val handle = obj.optString("handle", "").trim().removePrefix("@")
                    val userId = obj.optString("user_id", "").trim()
                    if (handle.isBlank() && userId.isBlank()) continue
                    add(
                        SavedAccountSlot(
                            userId = userId,
                            handle = handle,
                            displayName = obj.optString("display_name", handle).trim().ifBlank { handle },
                            avatarUrl = obj.optString("avatar_url", "").trim().takeIf { it.isNotEmpty() },
                            token = obj.optString("token", "").trim(),
                            refreshToken = obj.optString("refresh_token", "").trim(),
                            isVerifiedCccd = obj.optBoolean("is_verified_cccd", false),
                            lastUsedAtMs = obj.optLong("last_used_at_ms", 0L),
                        )
                    )
                }
            }
                .distinctBy { (it.userId.ifBlank { it.handle }).lowercase() }
                .sortedByDescending { it.lastUsedAtMs }
                .take(MAX_SAVED_DEVICE_ACCOUNTS)
        }.getOrDefault(emptyList())
    }

    private fun persistSlots(context: Context, slots: List<SavedAccountSlot>) {
        val arr = JSONArray()
        for (slot in slots.take(MAX_SAVED_DEVICE_ACCOUNTS)) {
            arr.put(
                JSONObject().apply {
                    put("user_id", slot.userId)
                    put("handle", slot.handle)
                    put("display_name", slot.displayName)
                    put("avatar_url", slot.avatarUrl.orEmpty())
                    put("token", slot.token)
                    put("refresh_token", slot.refreshToken)
                    put("is_verified_cccd", slot.isVerifiedCccd)
                    put("last_used_at_ms", slot.lastUsedAtMs)
                }
            )
        }
        val encrypted = encryptValue(arr.toString()) ?: return
        getPrefs(context).edit().putString(KEY_SLOTS_JSON, encrypted).apply()
    }

    fun saveCurrentAccount(context: Context, slot: SavedAccountSlot): List<SavedAccountSlot> {
        val normHandle = slot.handle.trim().removePrefix("@")
        if (normHandle.isBlank() && slot.userId.isBlank()) return loadSlots(context)
        val currentSlots = loadSlots(context)
        val existing = currentSlots.filterNot { item ->
            (slot.userId.isNotBlank() && item.userId.equals(slot.userId, ignoreCase = true)) ||
                (normHandle.isNotBlank() && item.handle.equals(normHandle, ignoreCase = true))
        }
        val matchedExisting = currentSlots.firstOrNull { item ->
            (slot.userId.isNotBlank() && item.userId.equals(slot.userId, ignoreCase = true)) ||
                (normHandle.isNotBlank() && item.handle.equals(normHandle, ignoreCase = true))
        }
        val effectiveToken = slot.token.ifBlank { matchedExisting?.token.orEmpty() }
        val effectiveRefreshToken = slot.refreshToken.ifBlank { matchedExisting?.refreshToken.orEmpty() }
        val next = (listOf(
            slot.copy(
                handle = normHandle,
                token = effectiveToken,
                refreshToken = effectiveRefreshToken,
                lastUsedAtMs = System.currentTimeMillis(),
            )
        ) + existing).take(MAX_SAVED_DEVICE_ACCOUNTS)
        persistSlots(context, next)
        return next
    }

    fun removeSlot(context: Context, userId: String, handle: String): List<SavedAccountSlot> {
        val normHandle = handle.trim().removePrefix("@")
        val next = loadSlots(context).filterNot { item ->
            (userId.isNotBlank() && item.userId.equals(userId, ignoreCase = true)) ||
                (normHandle.isNotBlank() && item.handle.equals(normHandle, ignoreCase = true))
        }
        persistSlots(context, next)
        return next
    }

    fun markPendingSwitch(context: Context, slot: SavedAccountSlot?) {
        val editor = getPrefs(context).edit()
            .remove(KEY_PENDING_SWITCH_TOKEN)
        if (slot == null) {
            editor.remove(KEY_PENDING_SWITCH_HANDLE)
        } else {
            editor.putString(KEY_PENDING_SWITCH_HANDLE, slot.handle)
        }
        editor.apply()
    }
}

/**
 * Kiến trúc điều hướng con của tab Hồ sơ (tuân thủ AGENTS.md - khóa cứng 5 tab đáy):
 *
 * 1. **Màn hình chính tab Hồ sơ (`showSettingsSubScreen == false`)** — Tối giản, chỉ hiển thị & chỉnh
 *    sửa thông tin công khai: Ảnh bìa parallax, Avatar (+ nút đổi ảnh), Tên hiển thị, `@username`
 *    kèm nút sao chép, Tiểu sử cá nhân, Biệt danh dành cho người thương, nút **"Lưu thông tin cá nhân"**
 *    và nút **"Chia sẻ trang cá nhân"** (mã QR / link cá nhân).
 * 2. **Nút Menu 3 gạch (`Icons.Rounded.Menu`)** đặt cố định tại góc trên cùng bên phải (bên trong
 *    `statusBarsPadding()` để không đè đồng hồ/pin), mở màn hình con **"Cài đặt & Bảo mật"**.
 * 3. **Màn hình con chuyên biệt `"Cài đặt & Bảo mật"` (`showSettingsSubScreen == true`)** — Ẩn thanh
 *    menu đáy, có nút Back quay lại Hồ sơ, chứa toàn bộ mục nhạy cảm & cấu hình hệ thống chia
 *    thành 3 nhóm thẻ rõ ràng (Liên hệ & Xác thực CCCD, Quyền riêng tư & Khóa ứng dụng, Hệ thống & Đăng xuất).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ProfileTabContent(
    stateViewModel: SoulLinkStateViewModel,
    engine: SoulLinkEngine,
    status: CoreStatusDto,
    profile: UserProfileUiModel,
    scaffoldInnerPadding: PaddingValues,
    themeMode: ThemeMode = ThemeMode.DARK,
    onThemeModeChange: (ThemeMode) -> Unit = {},
    showSettingsSubScreen: Boolean = false,
    onOpenSettingsSubScreen: () -> Unit = {},
    onCloseSettingsSubScreen: () -> Unit = {},
    showStoryArchiveSubScreen: Boolean = false,
    onOpenStoryArchiveSubScreen: () -> Unit = {},
    onCloseStoryArchiveSubScreen: () -> Unit = {},
    showCoupleSubScreen: Boolean = false,
    onOpenCoupleSubScreen: () -> Unit = {},
    onCloseCoupleSubScreen: () -> Unit = {},
    coupleSubScreenContent: @Composable (PaddingValues) -> Unit = {},
    onProfileUpdated: (UserProfileUiModel) -> Unit = {},
    onServerUrlUpdated: (String) -> Unit = {},
    onLockAppNow: () -> Unit,
    onLoggedOut: () -> Unit,
    onOpenUserProfile: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current
    val palette = LocalCouplePalette.current
    val imageLoader = LocalSoulLinkImageLoader.current
    val feedImageLoader = LocalFeedImageLoader.current
    val density = LocalDensity.current
    val scope = rememberCoroutineScope()

    val userStorageKey = remember(profile.id, profile.username) {
        profile.id.ifBlank { profile.username }.ifBlank { "default" }
    }

    var displayNameInput by rememberSaveable(profile.displayName) { mutableStateOf(profile.displayName) }
    var bioInput by rememberSaveable(profile.bio) { mutableStateOf(profile.bio) }
    var phoneInput by rememberSaveable(userStorageKey) {
        mutableStateOf(
            profile.phoneNumber.ifBlank {
                SoulLinkPreferences.migrateUserContactMetadataToRustIfNeeded(context, engine, userStorageKey).phoneNumber
            }
        )
    }
    var emailInput by rememberSaveable(userStorageKey) {
        mutableStateOf(
            profile.email.ifBlank {
                SoulLinkPreferences.migrateUserContactMetadataToRustIfNeeded(context, engine, userStorageKey).email
            }
        )
    }

    var isSavingProfile by remember { mutableStateOf(false) }
    var isUploadingAvatar by remember { mutableStateOf(false) }
    var pendingAvatarUri by remember { mutableStateOf<Uri?>(null) }
    var isUploadingCover by remember { mutableStateOf(false) }
    var pendingCoverUri by remember { mutableStateOf<Uri?>(null) }
    var profileFeedback by remember { mutableStateOf<String?>(null) }
    var profileFeedbackIsError by remember { mutableStateOf(false) }

    var showEditProfileSheet by rememberSaveable { mutableStateOf(false) }
    var showProfileMenuSheet by rememberSaveable { mutableStateOf(false) }
    var selectedContentTab by rememberSaveable { mutableIntStateOf(0) }
    var myProfilePosts by remember { mutableStateOf<List<FeedPostUiModel>>(emptyList()) }
    var isLoadingProfileTabs by remember { mutableStateOf(false) }
    var detailPostId by remember { mutableStateOf<String?>(null) }
    var reelsViewerIds by remember { mutableStateOf<Pair<String, List<String>>?>(null) }
    var reelsCommentPostId by remember { mutableStateOf<String?>(null) }
    var reelsSharePost by remember { mutableStateOf<FeedPostUiModel?>(null) }
    var reelsReportingPost by remember { mutableStateOf<FeedPostUiModel?>(null) }
    var reelsReportSuccessNotice by remember { mutableStateOf<String?>(null) }

    val detailPost = remember(
        detailPostId,
        myProfilePosts,
        stateViewModel.feedPosts,
        stateViewModel.clipPosts,
        stateViewModel.savedPosts,
        stateViewModel.likedPosts,
    ) {
        val pid = detailPostId ?: return@remember null
        myProfilePosts.firstOrNull { it.id == pid }
            ?: stateViewModel.clipPosts.firstOrNull { it.id == pid }
            ?: stateViewModel.feedPosts.firstOrNull { it.id == pid }
            ?: stateViewModel.savedPosts.firstOrNull { it.id == pid }
            ?: stateViewModel.likedPosts.firstOrNull { it.id == pid }
    }
    val reelsCommentPost = remember(
        reelsCommentPostId,
        myProfilePosts,
        stateViewModel.feedPosts,
        stateViewModel.clipPosts,
        stateViewModel.savedPosts,
        stateViewModel.likedPosts,
    ) {
        val pid = reelsCommentPostId ?: return@remember null
        myProfilePosts.firstOrNull { it.id == pid }
            ?: stateViewModel.clipPosts.firstOrNull { it.id == pid }
            ?: stateViewModel.feedPosts.firstOrNull { it.id == pid }
            ?: stateViewModel.savedPosts.firstOrNull { it.id == pid }
            ?: stateViewModel.likedPosts.firstOrNull { it.id == pid }
    }
    fun updateMyProfilePost(postId: String, transform: (FeedPostUiModel) -> FeedPostUiModel) {
        myProfilePosts = myProfilePosts.map { item ->
            if (item.id == postId) transform(item) else item
        }
    }
    var viewerTarget by remember { mutableStateOf<FeedImageViewerTarget?>(null) }
    var showChangeHandleDialog by rememberSaveable { mutableStateOf(false) }
    var handleInput by rememberSaveable(profile.username) { mutableStateOf(profile.username) }
    var handleError by remember { mutableStateOf<String?>(null) }
    var isUpdatingHandle by remember { mutableStateOf(false) }
    var nextAvailableAtIso by rememberSaveable { mutableStateOf<String?>(null) }

    var showShareProfileSheet by rememberSaveable { mutableStateOf(false) }
    var showAccountSwitcherSheet by rememberSaveable { mutableStateOf(false) }
    var showBugReportSheet by rememberSaveable { mutableStateOf(false) }
    var showAppInfoDialog by rememberSaveable { mutableStateOf(false) }
    var showProSellerSheet by rememberSaveable { mutableStateOf(false) }
    var mediaActionTarget by remember { mutableStateOf<ProfileMediaActionTarget?>(null) }
    var fullScreenMediaViewerTarget by remember { mutableStateOf<ProfileMediaActionTarget?>(null) }

    LaunchedEffect(
        profile.id,
        profile.username,
        profile.displayName,
        profile.avatarUrl,
        profile.isVerifiedRealUser,
    ) {
        if (profile.id.isNotBlank() || profile.username.isNotBlank()) {
            val token = withContext(Dispatchers.IO) {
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

    LaunchedEffect(profile.id) {
        if (profile.id.isNotBlank()) {
            stateViewModel.fetchProSellerStatus()
            isLoadingProfileTabs = true
            withContext(Dispatchers.IO) {
                runCatching { engine.getPublicUserProfile(profile.id).toUiModel() }
                    .onSuccess { detail ->
                        withContext(Dispatchers.Main) {
                            myProfilePosts = detail.posts
                            stateViewModel.syncPostsSnapshot(detail.posts)
                        }
                    }
                runCatching {
                    val saved = engine.fetchMyBookmarkedPosts().map { it.toUiModel() }.toImmutableList()
                    withContext(Dispatchers.Main) { stateViewModel.savedPosts = saved }
                }
                runCatching {
                    val liked = engine.fetchMyLikedPosts().map { it.toUiModel() }.toImmutableList()
                    withContext(Dispatchers.Main) { stateViewModel.likedPosts = liked }
                }
            }
            stateViewModel.fetchMarketItems(mine = true)
            isLoadingProfileTabs = false
        }
    }

    // Sync local phone/email from Rust Core SQLite into profile UI model on initial composition
    LaunchedEffect(userStorageKey) {
        val saved = withContext(Dispatchers.IO) {
            SoulLinkPreferences.migrateUserContactMetadataToRustIfNeeded(context, engine, userStorageKey)
        }
        if (saved.phoneNumber != profile.phoneNumber || saved.email != profile.email) {
            onProfileUpdated(profile.copy(phoneNumber = saved.phoneNumber, email = saved.email))
        }
    }

    if (showCoupleSubScreen) {
        BackHandler(enabled = !stateViewModel.showAlbumOverlay, onBack = onCloseCoupleSubScreen)
        Column(modifier = Modifier.fillMaxSize()) {
            if (!stateViewModel.showAlbumOverlay) {
                LiquidTopAppBar(
                    title = { Text("Không gian Couple & Hẹn hò", fontWeight = FontWeight.Bold) },
                    navigationIcon = {
                        IconButton(onClick = {
                            haptics.onSegmentTick()
                            onCloseCoupleSubScreen()
                        }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Quay lại Hồ sơ",
                            )
                        }
                    },
                )
            }
            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                coupleSubScreenContent(
                    PaddingValues(
                        start = 16.dp,
                        end = 16.dp,
                        top = 10.dp,
                        bottom = scaffoldInnerPadding.calculateBottomPadding() + 24.dp,
                    )
                )
            }
        }
        return
    }

    if (showStoryArchiveSubScreen) {
        // Điều hướng lồng vào màn hình con "Kho lưu trữ Story" (ẩn thanh menu đáy)
        StoryArchiveSubScreen(
            stateViewModel = stateViewModel,
            engine = engine,
            onBack = onCloseStoryArchiveSubScreen,
            onStoryReposted = {
                // Đánh dấu để bảng tin cập nhật ngay Story mới đăng lại
                stateViewModel.hasLoadedFeedOnce = false
            },
        )
        return
    }

    if (showSettingsSubScreen) {
        // Điều hướng lồng vào màn hình con "Cài đặt & Bảo mật" (ẩn thanh menu đáy)
        ProfileSettingsSubScreen(
            engine = engine,
            status = status,
            profile = profile,
            themeMode = themeMode,
            onThemeModeChange = onThemeModeChange,
            userStorageKey = userStorageKey,
            phoneInput = phoneInput,
            onPhoneInputChange = { phoneInput = it },
            emailInput = emailInput,
            onEmailInputChange = { emailInput = it },
            onProfileUpdated = onProfileUpdated,
            onServerUrlUpdated = onServerUrlUpdated,
            onLockAppNow = onLockAppNow,
            onLoggedOut = onLoggedOut,
            openCccdOnStart = stateViewModel.pendingOpenCccdVerification,
            onConsumedOpenCccd = { stateViewModel.pendingOpenCccdVerification = false },
            onBack = onCloseSettingsSubScreen,
        )
        return
    }

    val avatarPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            haptics.onSegmentTick()
            pendingAvatarUri = uri
        }
    }

    val coverPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            haptics.onSegmentTick()
            pendingCoverUri = uri
        }
    }

    val scrollState = rememberScrollState(initial = stateViewModel.profileScrollOffset)
    LaunchedEffect(scrollState) {
        snapshotFlow { scrollState.value }
            .distinctUntilChanged()
            .collect { offset ->
                stateViewModel.updateProfileScroll(offset)
            }
    }

    val primaryColor = MaterialTheme.colorScheme.primary
    val backgroundColor = MaterialTheme.colorScheme.background
    val coverHeight = 192.dp + scaffoldInnerPadding.calculateTopPadding()
    val avatarSize = 84.dp
    val avatarOverlap = avatarSize / 2

    val effectiveDisplayName = profile.displayName
        .ifBlank { profile.username }
        .ifBlank { "Tài khoản Meyin" }
    val avatarInitial = effectiveDisplayName.trim().take(1).uppercase().ifBlank { "?" }
    val handlePart = profile.username.takeIf { it.isNotBlank() }?.let { "@$it" }.orEmpty()
    val moodPart = profile.moodStatus.takeIf { it.isNotBlank() }.orEmpty()
    val headerSubtitle = listOf(handlePart, moodPart).filter { it.isNotBlank() }.joinToString(" · ")

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(scrollState)
            .imePadding()
            .padding(bottom = scaffoldInnerPadding.calculateBottomPadding() + 36.dp),
    ) {
        // Khung Ảnh bìa tràn lề trên (Edge-to-Edge) + Avatar tròn nổi đè mép dưới bên trái
        Box(modifier = Modifier.fillMaxWidth()) {
            Column(modifier = Modifier.fillMaxWidth()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(coverHeight)
                        .clip(RoundedCornerShape(bottomStart = 18.dp, bottomEnd = 18.dp))
                        .clickable(enabled = !isUploadingCover) {
                            haptics.onSegmentTick()
                            mediaActionTarget = ProfileMediaActionTarget.COVER
                        },
                ) {
                    val coverUrl = profile.coverUrl?.takeIf { it.isNotBlank() }
                    if (coverUrl != null) {
                        val coverModel = remember(profile.id, coverUrl) {
                            val data: Any = when {
                                coverUrl.startsWith("http") -> coverUrl
                                coverUrl.startsWith("/uploads/") -> ProtectedRemoteImageModel(path = coverUrl)
                                else -> EncryptedMediaModel(mediaId = coverUrl)
                            }
                            ImageRequest.Builder(context)
                                .data(data)
                                .memoryCacheKey("profile_cover_${profile.id}_$coverUrl")
                                .diskCacheKey("profile_cover_${profile.id}_$coverUrl")
                                .memoryCachePolicy(CachePolicy.ENABLED)
                                .diskCachePolicy(CachePolicy.ENABLED)
                                .build()
                        }
                        AsyncImage(
                            model = coverModel,
                            imageLoader = imageLoader,
                            contentDescription = "Ảnh bìa cá nhân",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                        // Lớp phủ tối nhẹ ở cạnh trên giúp icon thanh trạng thái và nút menu dễ nhìn
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(88.dp)
                                .background(
                                    Brush.verticalGradient(
                                        colors = listOf(
                                            Color.Black.copy(alpha = 0.36f),
                                            Color.Transparent,
                                        )
                                    )
                                ),
                        )
                    } else {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(
                                    Brush.linearGradient(
                                        colors = listOf(
                                            primaryColor.copy(alpha = 0.24f),
                                            palette.heartColor.copy(alpha = 0.16f),
                                            MaterialTheme.colorScheme.surfaceContainer,
                                        )
                                    )
                                ),
                        )
                    }

                    // Nút Lịch sử Story & Menu Cài đặt ở góc trên bên phải
                    Row(
                        modifier = Modifier
                            .align(Alignment.TopEnd)
                            .statusBarsPadding()
                            .padding(horizontal = 16.dp, vertical = 10.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = CircleShape,
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                            ),
                            modifier = Modifier.size(40.dp),
                        ) {
                            IconButton(
                                onClick = {
                                    haptics.onSegmentTick()
                                    onOpenStoryArchiveSubScreen()
                                },
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.History,
                                    contentDescription = "Kho lưu trữ Story",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }

                        Surface(
                            color = MaterialTheme.colorScheme.surfaceContainerHigh,
                            shape = CircleShape,
                            border = BorderStroke(
                                1.dp,
                                MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                            ),
                            modifier = Modifier.size(40.dp),
                        ) {
                            IconButton(
                                onClick = {
                                    haptics.onSegmentTick()
                                    showProfileMenuSheet = true
                                },
                                modifier = Modifier.fillMaxSize(),
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Menu,
                                    contentDescription = "Mở menu tiện ích & cài đặt",
                                    tint = MaterialTheme.colorScheme.onSurface,
                                )
                            }
                        }
                    }

                    // Nút "Đổi ảnh bìa" nhỏ gọn nền tối bán trong suốt ở góc dưới bên phải
                    Surface(
                        color = Color.Black.copy(alpha = 0.62f),
                        contentColor = Color.White,
                        shape = RoundedCornerShape(999.dp),
                        border = BorderStroke(1.dp, Color.White.copy(alpha = 0.22f)),
                        modifier = Modifier
                            .align(Alignment.BottomEnd)
                            .padding(end = 14.dp, bottom = 12.dp)
                            .clip(RoundedCornerShape(999.dp))
                            .clickable(enabled = !isUploadingCover) {
                                haptics.onSegmentTick()
                                coverPicker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                )
                            },
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            if (isUploadingCover) {
                                DoffZuckRefreshIndicator(
                                    size = 16.dp,
                                    tint = Color.White,
                                )
                            } else {
                                Icon(
                                    imageVector = Icons.Default.CameraAlt,
                                    contentDescription = "Đổi ảnh bìa",
                                    tint = Color.White,
                                    modifier = Modifier.size(15.dp),
                                )
                            }
                            Text(
                                text = if (isUploadingCover) "Đang tải..." else "Đổi ảnh bìa",
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                color = Color.White,
                            )
                        }
                    }
                }

                // Vùng tên & @username nằm ngay dưới phần Avatar nổi, bên dưới mép ảnh bìa
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(
                            start = 16.dp + avatarSize + 14.dp,
                            end = 16.dp,
                            top = 10.dp,
                            bottom = 4.dp,
                        ),
                    verticalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = effectiveDisplayName,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false),
                        )
                        if (profile.isVerifiedRealUser) {
                            VerifiedRealUserBadge(compact = true)
                        }
                        if (stateViewModel.proSellerStatus?.sellerTier.equals("pro", ignoreCase = true)) {
                            ProSellerBadge(compact = true)
                        }
                    }
                    if (headerSubtitle.isNotBlank()) {
                        Text(
                            text = headerSubtitle,
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // Avatar tròn nổi đè lên mép dưới bên trái của khung ảnh bìa — bấm trực tiếp để mở Sửa hồ sơ
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .padding(start = 16.dp, top = coverHeight - avatarOverlap)
                    .size(avatarSize)
                    .clickable(enabled = !isUploadingAvatar) {
                        haptics.onSegmentTick()
                        showEditProfileSheet = true
                    },
            ) {
                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxSize()
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primaryContainer)
                        .border(3.dp, backgroundColor, CircleShape),
                ) {
                    val avatarUrl = profile.avatarUrl?.takeIf { it.isNotBlank() }
                    if (avatarUrl != null) {
                        val avatarModel = remember(profile.id, avatarUrl) {
                            val data: Any = when {
                                avatarUrl.startsWith("http") -> avatarUrl
                                avatarUrl.startsWith("/uploads/") -> ProtectedRemoteImageModel(path = avatarUrl)
                                else -> EncryptedMediaModel(mediaId = avatarUrl)
                            }
                            ImageRequest.Builder(context)
                                .data(data)
                                .memoryCacheKey("profile_avatar_${profile.id}_$avatarUrl")
                                .diskCacheKey("profile_avatar_${profile.id}_$avatarUrl")
                                .memoryCachePolicy(CachePolicy.ENABLED)
                                .diskCachePolicy(CachePolicy.ENABLED)
                                .build()
                        }
                        AsyncImage(
                            model = avatarModel,
                            imageLoader = imageLoader,
                            contentDescription = effectiveDisplayName,
                            contentScale = ContentScale.Crop,
                            modifier = Modifier.fillMaxSize(),
                        )
                    } else {
                        Text(
                            text = avatarInitial,
                            style = MaterialTheme.typography.headlineMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                    }
                }

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .size(26.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.primary)
                        .border(2.dp, backgroundColor, CircleShape),
                ) {
                    if (isUploadingAvatar) {
                        DoffZuckRefreshIndicator(
                            size = 15.dp,
                            tint = MaterialTheme.colorScheme.onPrimary,
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Default.CameraAlt,
                            contentDescription = "Đổi ảnh đại diện",
                            tint = MaterialTheme.colorScheme.onPrimary,
                            modifier = Modifier.size(13.dp),
                        )
                    }
                }
            }
        }

        val allMyPosts = remember(myProfilePosts, stateViewModel.feedPosts, profile.id) {
            if (myProfilePosts.isNotEmpty()) {
                myProfilePosts
            } else {
                stateViewModel.feedPosts.filter {
                    it.isMine || (profile.id.isNotBlank() && it.authorId == profile.id)
                }
            }
        }
        val publicPosts = remember(allMyPosts) {
            allMyPosts.filterNot {
                it.visibility.equals("PRIVATE", ignoreCase = true) ||
                    it.visibility.equals("ONLY_ME", ignoreCase = true)
            }
        }
        val privatePosts = remember(allMyPosts) {
            allMyPosts.filter {
                it.visibility.equals("PRIVATE", ignoreCase = true) ||
                    it.visibility.equals("ONLY_ME", ignoreCase = true)
            }
        }

        // Vùng tiểu sử + thống kê gọn gàng theo phong cách TikTok
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            val bioText = profile.bio.trim()
            if (bioText.isNotBlank()) {
                Text(
                    text = bioText,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${allMyPosts.size}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "Bài đăng",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${stateViewModel.cachedFriends.size}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "Bạn bè",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = "${stateViewModel.likedPosts.size}",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                    Text(
                        text = "Đã thích",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            OutlinedButton(
                onClick = {
                    haptics.onSegmentTick()
                    showEditProfileSheet = true
                },
                shape = RoundedCornerShape(999.dp),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Icon(
                    imageVector = Icons.Default.Edit,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(modifier = Modifier.width(6.dp))
                Text(
                    text = "Chỉnh sửa hồ sơ",
                    style = MaterialTheme.typography.labelLarge,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }

        // Thanh Tab nội dung thu gọn chỉ hiển thị Icon kiểu TikTok
        val profileTabs = remember {
            listOf(
                Icons.Rounded.GridOn to "Bài đăng / Video",
                Icons.Rounded.ShoppingBag to "Cửa hàng / Sản phẩm",
                Icons.Rounded.Lock to "Nội dung riêng tư",
                Icons.Rounded.Bookmark to "Nội dung đã lưu",
                Icons.Rounded.FavoriteBorder to "Nội dung đã thích",
            )
        }
        TabRow(
            selectedTabIndex = selectedContentTab,
            containerColor = backgroundColor,
            contentColor = MaterialTheme.colorScheme.onBackground,
            indicator = { tabPositions ->
                if (selectedContentTab in tabPositions.indices) {
                    TabRowDefaults.SecondaryIndicator(
                        modifier = Modifier.tabIndicatorOffset(tabPositions[selectedContentTab]),
                        height = 2.dp,
                        color = MaterialTheme.colorScheme.onBackground,
                    )
                }
            },
            divider = {
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
            },
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp),
        ) {
            profileTabs.forEachIndexed { index, (icon, label) ->
                val selected = selectedContentTab == index
                Tab(
                    selected = selected,
                    onClick = {
                        haptics.onSegmentTick()
                        selectedContentTab = index
                    },
                    modifier = Modifier.height(42.dp),
                    icon = {
                        Icon(
                            imageVector = icon,
                            contentDescription = label,
                            tint = if (selected) {
                                MaterialTheme.colorScheme.onBackground
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
                            },
                            modifier = Modifier.size(21.dp),
                        )
                    },
                )
            }
        }

        Spacer(modifier = Modifier.height(4.dp))

        // Nội dung tương ứng theo Tab đang chọn
        when (selectedContentTab) {
            0 -> ProfilePostsAndVideosCarousels(
                posts = publicPosts,
                isLoading = isLoadingProfileTabs && publicPosts.isEmpty(),
                emptyText = "Chưa có bài đăng hoặc video công khai nào.",
                feedImageLoader = feedImageLoader,
                onOpenPostDetail = { detailPostId = it.id },
                onOpenVideoReels = { video, allVideos ->
                    reelsViewerIds = video.id to allVideos.map { it.id }
                },
            )
            1 -> {
                val marketList = stateViewModel.myMarketItems
                if (isLoadingProfileTabs && marketList.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(160.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        MeyinLoadingIndicator(strokeWidth = 2.dp)
                    }
                } else if (marketList.isEmpty()) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(32.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "Chưa có sản phẩm nào trong cửa hàng.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }
                } else {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        marketList.forEach { item ->
                            Surface(
                                color = MaterialTheme.colorScheme.surfaceContainer,
                                shape = RoundedCornerShape(14.dp),
                                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                modifier = Modifier.fillMaxWidth(),
                            ) {
                                Row(
                                    modifier = Modifier.padding(12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                                ) {
                                    val thumb = item.mediaUrls.firstOrNull()
                                    if (!thumb.isNullOrBlank()) {
                                        AsyncImage(
                                            model = when {
                                                thumb.startsWith("http") -> thumb
                                                thumb.startsWith("/uploads/") -> ProtectedRemoteImageModel(path = thumb)
                                                else -> EncryptedMediaModel(mediaId = thumb)
                                            },
                                            imageLoader = imageLoader,
                                            contentDescription = item.title,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(56.dp)
                                                .clip(RoundedCornerShape(10.dp)),
                                        )
                                    } else {
                                        Box(
                                            contentAlignment = Alignment.Center,
                                            modifier = Modifier
                                                .size(56.dp)
                                                .clip(RoundedCornerShape(10.dp))
                                                .background(MaterialTheme.colorScheme.surfaceVariant),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Rounded.ShoppingBag,
                                                contentDescription = null,
                                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                            )
                                        }
                                    }
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = item.title,
                                            style = MaterialTheme.typography.bodyMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = "${item.price} đ",
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.primary,
                                            fontWeight = FontWeight.Bold,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
            2 -> ProfilePostsAndVideosCarousels(
                posts = privatePosts,
                isLoading = isLoadingProfileTabs && privatePosts.isEmpty(),
                emptyText = "Chưa có nội dung riêng tư nào.",
                feedImageLoader = feedImageLoader,
                onOpenPostDetail = { detailPostId = it.id },
                onOpenVideoReels = { video, allVideos ->
                    reelsViewerIds = video.id to allVideos.map { it.id }
                },
            )
            3 -> ProfilePostsAndVideosCarousels(
                posts = stateViewModel.savedPosts,
                isLoading = isLoadingProfileTabs && stateViewModel.savedPosts.isEmpty(),
                emptyText = "Chưa có nội dung đã lưu.",
                feedImageLoader = feedImageLoader,
                onOpenPostDetail = { detailPostId = it.id },
                onOpenVideoReels = { video, allVideos ->
                    reelsViewerIds = video.id to allVideos.map { it.id }
                },
            )
            else -> ProfilePostsAndVideosCarousels(
                posts = stateViewModel.likedPosts,
                isLoading = isLoadingProfileTabs && stateViewModel.likedPosts.isEmpty(),
                emptyText = "Chưa có nội dung đã thích.",
                feedImageLoader = feedImageLoader,
                onOpenPostDetail = { detailPostId = it.id },
                onOpenVideoReels = { video, allVideos ->
                    reelsViewerIds = video.id to allVideos.map { it.id }
                },
            )
        }
    }

    // Dialog: Cắt 1:1 & Xem trước Ảnh đại diện trước khi tải lên
    pendingAvatarUri?.let { selectedAvatarUri ->
        SquareImageCropAndPreviewDialog(
            uri = selectedAvatarUri,
            title = "Cắt ảnh đại diện",
            confirmButtonText = "Xác nhận & Lưu",
            previewName = effectiveDisplayName,
            previewHandle = handlePart.ifBlank { "@user" },
            isCircularMask = true,
            isUploading = isUploadingAvatar,
            onDismiss = {
                if (!isUploadingAvatar) {
                    pendingAvatarUri = null
                }
            },
            onConfirm = { cropRect ->
                scope.launch {
                    isUploadingAvatar = true
                    profileFeedback = null
                    stateViewModel.profileDiagnosticError = null
                    try {
                        val webpBytes = ImageFilterProcessor.renderAvatarWebpBytes(
                            context = context,
                            uri = selectedAvatarUri,
                            cropRect = cropRect,
                        )
                        val localMediaId = "avatar-local-${System.currentTimeMillis()}"
                        withContext(Dispatchers.IO) {
                            engine.storeEncryptedMedia(localMediaId, webpBytes)
                        }
                        val remoteAvatarUrl = withContext(Dispatchers.IO) {
                            engine.uploadAvatarBytes(webpBytes)
                        }
                        onProfileUpdated(profile.copy(avatarUrl = remoteAvatarUrl))
                        pendingAvatarUri = null
                        haptics.onPinUnlockSuccess()
                        profileFeedback = "Đã cập nhật ảnh đại diện thành công!"
                        profileFeedbackIsError = false
                    } catch (e: Exception) {
                        haptics.onPinUnlockError()
                        val baseUrl = withContext(Dispatchers.IO) {
                            runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                        }
                        stateViewModel.profileDiagnosticError = e.toDiagnosticError(
                            featureName = "Profile_Avatar",
                            endpointOrSource = "$baseUrl/api/v1/users/avatar",
                        )
                        pendingAvatarUri = null
                    } finally {
                        isUploadingAvatar = false
                    }
                }
            },
        )
    }

    // Dialog: Cắt & xem trước Ảnh bìa 16:9 trước khi nén & tải lên
    pendingCoverUri?.let { selectedUri ->
        CoverPhotoCropDialog(
            uri = selectedUri,
            isUploading = isUploadingCover,
            onDismiss = {
                if (!isUploadingCover) {
                    pendingCoverUri = null
                }
            },
            onConfirm = { cropRect ->
                scope.launch {
                    isUploadingCover = true
                    profileFeedback = null
                    stateViewModel.profileDiagnosticError = null
                    try {
                        val coverBytes = ImageFilterProcessor.renderCoverPhotoBytes(
                            context = context,
                            uri = selectedUri,
                            cropRect = cropRect,
                        )
                        val localMediaId = "cover-local-${System.currentTimeMillis()}"
                        withContext(Dispatchers.IO) {
                            engine.storeEncryptedMedia(localMediaId, coverBytes)
                        }
                        val remoteCoverUrl = withContext(Dispatchers.IO) {
                            engine.uploadCoverBytes(coverBytes)
                        }
                        onProfileUpdated(profile.copy(coverUrl = remoteCoverUrl))
                        pendingCoverUri = null
                        haptics.onPinUnlockSuccess()
                        profileFeedback = "Đã cập nhật ảnh bìa thành công!"
                        profileFeedbackIsError = false
                    } catch (e: Exception) {
                        haptics.onPinUnlockError()
                        val baseUrl = withContext(Dispatchers.IO) {
                            runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                        }
                        stateViewModel.profileDiagnosticError = e.toDiagnosticError(
                            featureName = "Profile_Cover",
                            endpointOrSource = "$baseUrl/api/v1/users/cover",
                        )
                        pendingCoverUri = null
                    } finally {
                        isUploadingCover = false
                    }
                }
            },
        )
    }

    // BottomSheet: Chuyển đổi nhanh tối đa 3 tài khoản trên thiết bị
    if (showAccountSwitcherSheet) {
        AccountSwitcherModalBottomSheet(
            engine = engine,
            profile = profile,
            imageLoader = imageLoader,
            onDismiss = { showAccountSwitcherSheet = false },
            onSwitchSessionRequested = {
                showAccountSwitcherSheet = false
                engine.logout()
                onLoggedOut()
            },
        )
    }

    // BottomSheet: Chia sẻ trang cá nhân (Mã QR & Link tài khoản)
    if (showShareProfileSheet) {
        ShareProfileBottomSheet(
            profile = profile,
            engine = engine,
            imageLoader = imageLoader,
            cachedFriends = stateViewModel.cachedFriends,
            onOpenUserProfile = onOpenUserProfile,
            onDismiss = { showShareProfileSheet = false },
        )
    }

    // BottomSheet: Liên hệ nhà phát triển & Báo cáo sự cố
    if (showBugReportSheet) {
        BugReportModalBottomSheet(
            engine = engine,
            profile = profile,
            userStorageKey = userStorageKey,
            phoneInput = phoneInput,
            emailInput = emailInput,
            onEmailSaved = { savedEmail ->
                emailInput = savedEmail
                onProfileUpdated(profile.copy(email = savedEmail))
            },
            onDismiss = { showBugReportSheet = false },
        )
    }

    if (showProSellerSheet) {
        ProSellerApplyBottomSheet(
            stateViewModel = stateViewModel,
            onDismiss = { showProSellerSheet = false },
        )
    }

    if (showAppInfoDialog) {
        AppInfoDialog(
            engine = engine,
            onDismiss = { showAppInfoDialog = false },
        )
    }

    // BottomSheet: Sửa hồ sơ khi bấm trực tiếp vào Avatar
    if (showEditProfileSheet) {
        val editSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        ModalBottomSheet(
            onDismissRequest = { showEditProfileSheet = false },
            sheetState = editSheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Sửa hồ sơ",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    OutlinedButton(
                        onClick = {
                            haptics.onSegmentTick()
                            mediaActionTarget = ProfileMediaActionTarget.AVATAR
                        },
                        enabled = !isUploadingAvatar,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Default.CameraAlt,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Đổi Avatar", maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = {
                            haptics.onSegmentTick()
                            mediaActionTarget = ProfileMediaActionTarget.COVER
                        },
                        enabled = !isUploadingCover,
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(
                            imageVector = Icons.Default.PhotoLibrary,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                        )
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Đổi ảnh bìa", maxLines = 1)
                    }
                }

                Surface(
                    color = MaterialTheme.colorScheme.surfaceContainerHighest,
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = "Username định danh",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                            Text(
                                text = "@${profile.username.ifBlank { "meyin" }}",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.primary,
                            )
                        }
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            TextButton(
                                onClick = {
                                    haptics.onSegmentTick()
                                    handleInput = profile.username
                                    handleError = null
                                    showChangeHandleDialog = true
                                },
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = "Đổi @handle",
                                    modifier = Modifier.size(15.dp),
                                )
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Đổi", style = MaterialTheme.typography.labelMedium)
                            }
                            IconButton(
                                onClick = {
                                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                    cm.setPrimaryClip(ClipData.newPlainText("Username", "@${profile.username}"))
                                    haptics.onPinUnlockSuccess()
                                    profileFeedback = "Đã sao chép @${profile.username}"
                                    profileFeedbackIsError = false
                                },
                                modifier = Modifier.size(32.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Default.ContentCopy,
                                    contentDescription = "Sao chép username",
                                    modifier = Modifier.size(16.dp),
                                )
                            }
                        }
                    }
                }

                OutlinedTextField(
                    value = displayNameInput,
                    onValueChange = { displayNameInput = it },
                    label = { Text("Tên hiển thị") },
                    placeholder = { Text("Nhập tên hiển thị...") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )

                OutlinedTextField(
                    value = bioInput,
                    onValueChange = { bioInput = it },
                    label = { Text("Tiểu sử cá nhân") },
                    placeholder = { Text("Giới thiệu ngắn về bạn...") },
                    maxLines = 3,
                    modifier = Modifier.fillMaxWidth(),
                )

                InlineErrorDiagnosticText(
                    error = stateViewModel.profileDiagnosticError,
                    modifier = Modifier.fillMaxWidth(),
                )

                profileFeedback?.takeIf { it.isNotBlank() }?.let { msg ->
                    Text(
                        text = msg,
                        style = MaterialTheme.typography.labelMedium,
                        color = if (profileFeedbackIsError) {
                            MaterialTheme.colorScheme.error
                        } else {
                            MaterialTheme.colorScheme.primary
                        },
                    )
                }

                Button(
                    onClick = {
                        val cleanName = displayNameInput.trim()
                        if (cleanName.isEmpty()) {
                            haptics.onPinUnlockError()
                            stateViewModel.profileDiagnosticError = diagnosticError(
                                featureName = "Profile_Update",
                                reason = "ValidationError (Empty DisplayName)",
                                endpointOrSource = "ProfileTabContent",
                                rawDetail = "Tên hiển thị không được để trống.",
                            )
                            return@Button
                        }
                        scope.launch {
                            isSavingProfile = true
                            profileFeedback = null
                            stateViewModel.profileDiagnosticError = null
                            val updateRes = withContext(Dispatchers.IO) {
                                runCatching {
                                    engine.updateMyProfile(
                                        displayName = cleanName,
                                        bio = bioInput.trim(),
                                        nicknameForPartner = profile.nicknameForPartner,
                                        profileTheme = profile.profileTheme,
                                    )
                                }
                            }
                            updateRes.onSuccess { updatedFromServer ->
                                val nextProfile = updatedFromServer.toUiModel().copy(
                                    phoneNumber = profile.phoneNumber,
                                    email = profile.email,
                                )
                                onProfileUpdated(nextProfile)
                                haptics.onPinUnlockSuccess()
                                profileFeedback = "Đã lưu thông tin cá nhân thành công!"
                                profileFeedbackIsError = false
                                showEditProfileSheet = false
                            }.onFailure { err ->
                                haptics.onPinUnlockError()
                                val baseUrl = withContext(Dispatchers.IO) {
                                    runCatching { engine.getCoreStatus().apiBaseUrl }.getOrDefault("")
                                }
                                stateViewModel.profileDiagnosticError = err.toDiagnosticError(
                                    featureName = "Profile_Update",
                                    endpointOrSource = "$baseUrl/api/v1/users/me",
                                )
                            }
                            isSavingProfile = false
                        }
                    },
                    enabled = !isSavingProfile,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (isSavingProfile) {
                        DoffZuckRefreshIndicator(size = 18.dp)
                        Spacer(modifier = Modifier.width(8.dp))
                    } else {
                        Icon(
                            imageVector = Icons.Default.Save,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                    }
                    Text(if (isSavingProfile) "Đang lưu..." else "Lưu thông tin cá nhân")
                }
            }
        }
    }

    if (showChangeHandleDialog) {
        val isCooldownActive = remember(nextAvailableAtIso) {
            nextAvailableAtIso?.let { iso ->
                runCatching {
                    java.time.OffsetDateTime.parse(iso).isAfter(java.time.OffsetDateTime.now())
                }.getOrDefault(false)
            } ?: false
        }
        val nextAvailableFormatted = remember(nextAvailableAtIso) {
            formatHandleCooldownVietnamTime(nextAvailableAtIso)
        }
        val isHandleValid = handleInput.length in 3..15 &&
            handleInput != profile.username &&
            !isCooldownActive

        AlertDialog(
            onDismissRequest = { if (!isUpdatingHandle) showChangeHandleDialog = false },
            title = { Text("Đổi @handle định danh") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    OutlinedTextField(
                        value = handleInput,
                        onValueChange = { raw ->
                            val filtered = raw.lowercase().filter { c ->
                                c in 'a'..'z' || c in '0'..'9' || c == '_'
                            }
                            if (filtered.length <= 15) {
                                handleInput = filtered
                                handleError = null
                            }
                        },
                        label = { Text("Handle mới") },
                        prefix = { Text("@") },
                        singleLine = true,
                        enabled = !isUpdatingHandle && !isCooldownActive,
                        supportingText = {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                Text("Chỉ gồm a-z, 0-9, _ (3–15 ký tự)")
                                Text("${handleInput.length}/15")
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = "Sau khi đổi, bạn cần chờ đủ 7 ngày mới có thể đổi lại lần tiếp theo.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (nextAvailableFormatted != null) {
                        Text(
                            text = "Có thể đổi lại vào: $nextAvailableFormatted (giờ Việt Nam)",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    handleError?.takeIf { it.isNotBlank() }?.let { err ->
                        Text(
                            text = err,
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                }
            },
            confirmButton = {
                Button(
                    onClick = {
                        haptics.onSegmentTick()
                        val targetHandle = handleInput.trim()
                        scope.launch {
                            isUpdatingHandle = true
                            handleError = null
                            val res = withContext(Dispatchers.IO) {
                                runCatching { engine.updateMyHandle(targetHandle) }
                            }
                            res.onSuccess { updated ->
                                onProfileUpdated(profile.copy(username = updated.handle))
                                nextAvailableAtIso = updated.nextAvailableAtIso
                                showChangeHandleDialog = false
                                profileFeedback = "Đã cập nhật @handle thành @${updated.handle}"
                                profileFeedbackIsError = false
                                haptics.onPinUnlockSuccess()
                            }.onFailure { err ->
                                haptics.onPinUnlockError()
                                val (friendlyMsg, unlockIso) = parseHandleUpdateError(err)
                                if (!unlockIso.isNullOrBlank()) {
                                    nextAvailableAtIso = unlockIso
                                }
                                handleError = friendlyMsg
                            }
                            isUpdatingHandle = false
                        }
                    },
                    enabled = isHandleValid && !isUpdatingHandle,
                ) {
                    Text(if (isUpdatingHandle) "Đang lưu..." else "Lưu")
                }
            },
            dismissButton = {
                TextButton(
                    onClick = { showChangeHandleDialog = false },
                    enabled = !isUpdatingHandle,
                ) {
                    Text("Hủy")
                }
            },
        )
    }

    // BottomSheet: Menu tiện ích & cài đặt khi bấm vào icon 3 gạch góc trên phải
    if (showProfileMenuSheet) {
        val menuSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
        val proStatus = stateViewModel.proSellerStatus
        val sellerTier = proStatus?.sellerTier ?: "personal"
        val isPro = sellerTier.equals("pro", ignoreCase = true)
        val isPendingPro = sellerTier.equals("pending_pro", ignoreCase = true)

        ModalBottomSheet(
            onDismissRequest = { showProfileMenuSheet = false },
            sheetState = menuSheetState,
            containerColor = MaterialTheme.colorScheme.surfaceContainer,
            contentColor = MaterialTheme.colorScheme.onSurface,
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp)
                    .padding(bottom = 24.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    text = "Menu & Tiện ích",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(bottom = 4.dp),
                )

                ProfileMenuSheetRow(
                    icon = Icons.Default.QrCode2,
                    title = "Chia sẻ trang cá nhân",
                    onClick = {
                        haptics.onSegmentTick()
                        showProfileMenuSheet = false
                        showShareProfileSheet = true
                    },
                )
                ProfileMenuSheetRow(
                    icon = Icons.Rounded.Storefront,
                    title = when {
                        isPro -> "Tài khoản Bán chuyên"
                        isPendingPro -> "Đang duyệt Bán chuyên"
                        else -> "Đăng ký Bán chuyên"
                    },
                    onClick = {
                        haptics.onSegmentTick()
                        showProfileMenuSheet = false
                        if (!profile.isVerifiedRealUser) {
                            stateViewModel.pendingOpenCccdVerification = true
                            onOpenSettingsSubScreen()
                        } else if (!isPro && !isPendingPro) {
                            showProSellerSheet = true
                        }
                    },
                )
                ProfileMenuSheetRow(
                    icon = Icons.Default.BugReport,
                    title = "Liên hệ & Báo cáo sự cố",
                    onClick = {
                        haptics.onSegmentTick()
                        showProfileMenuSheet = false
                        showBugReportSheet = true
                    },
                )
                HorizontalDivider(
                    thickness = 0.5.dp,
                    color = MaterialTheme.colorScheme.outlineVariant,
                )
                ProfileMenuSheetRow(
                    icon = Icons.Default.Security,
                    title = "Cài đặt & Bảo mật",
                    onClick = {
                        haptics.onSegmentTick()
                        showProfileMenuSheet = false
                        onOpenSettingsSubScreen()
                    },
                )
            }
        }
    }

    mediaActionTarget?.let { target ->
        val isAvatarTarget = target == ProfileMediaActionTarget.AVATAR
        val currentImageUrl = if (isAvatarTarget) {
            profile.avatarUrl?.takeIf { it.isNotBlank() }
        } else {
            profile.coverUrl?.takeIf { it.isNotBlank() }
        }
        ProfileMediaOptionsBottomSheet(
            target = target,
            hasImage = currentImageUrl != null,
            onViewImage = {
                mediaActionTarget = null
                if (currentImageUrl != null) {
                    fullScreenMediaViewerTarget = target
                }
            },
            onPickNewImage = {
                mediaActionTarget = null
                val request = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                if (isAvatarTarget) {
                    avatarPicker.launch(request)
                } else {
                    coverPicker.launch(request)
                }
            },
            onDismiss = { mediaActionTarget = null },
        )
    }

    fullScreenMediaViewerTarget?.let { target ->
        val isAvatarTarget = target == ProfileMediaActionTarget.AVATAR
        val imageUrl = if (isAvatarTarget) profile.avatarUrl else profile.coverUrl
        if (!imageUrl.isNullOrBlank()) {
            ProfileFullScreenImageViewerDialog(
                title = if (isAvatarTarget) "Ảnh đại diện" else "Ảnh bìa",
                imageUrl = imageUrl,
                imageLoader = imageLoader,
                onDismiss = { fullScreenMediaViewerTarget = null },
            )
        } else {
            fullScreenMediaViewerTarget = null
        }
    }

    detailPost?.let { selectedPost ->
        Dialog(
            onDismissRequest = { detailPostId = null },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
        ) {
            ConfigureEdgeToEdgeDialogWindow(isDarkBackground = true)
            BackHandler { detailPostId = null }
            Surface(
                color = MaterialTheme.colorScheme.background,
                modifier = Modifier.fillMaxSize(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .statusBarsPadding()
                        .navigationBarsPadding(),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 8.dp, vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(onClick = { detailPostId = null }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                                contentDescription = "Đóng chi tiết bài viết",
                            )
                        }
                        Text(
                            text = "Chi tiết bài đăng",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    HorizontalDivider(
                        thickness = 0.5.dp,
                        color = MaterialTheme.colorScheme.outlineVariant,
                    )
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(16.dp),
                    ) {
                        FeedPostCard(
                            post = selectedPost,
                            isOwnPost = isOwnFeedPost(selectedPost, profile.id, profile.username),
                            engine = engine,
                            imageLoader = imageLoader,
                            feedImageLoader = feedImageLoader,
                            heartColor = palette.heartColor,
                            motionState = rememberLiquidGlassMotionState(),
                            sharedPlayer = null,
                            isActiveVideo = false,
                            isVideoMuted = true,
                            isVideoBuffering = false,
                            isVideoFirstFrameRendered = false,
                            isVideoManuallyPaused = false,
                            videoErrorMessage = null,
                            onToggleVideoMute = {},
                            onOpenVideoFullScreen = { _ ->
                                val vList = myProfilePosts.filter { !resolvePostVideoPath(it).isNullOrBlank() }
                                    .ifEmpty { listOf(selectedPost) }
                                detailPostId = null
                                reelsViewerIds = selectedPost.id to vList.map { it.id }
                            },
                            onRetryVideo = {},
                            onToggleLike = {
                                scope.launch {
                                    stateViewModel.reactToPost(selectedPost, if (selectedPost.isLiked) null else "heart")
                                        .onSuccess { authPost ->
                                            updateMyProfilePost(authPost.id) {
                                                it.copy(
                                                    isLiked = authPost.isLiked,
                                                    likesCount = authPost.likesCount,
                                                    userReaction = authPost.userReaction,
                                                    reactionsCount = authPost.reactionsCount,
                                                )
                                            }
                                        }
                                }
                            },
                            onToggleBookmark = {
                                scope.launch(Dispatchers.IO) {
                                    runCatching { engine.togglePostBookmark(selectedPost.id) }.onSuccess { saved ->
                                        withContext(Dispatchers.Main) {
                                            updateMyProfilePost(selectedPost.id) { it.copy(isBookmarked = saved) }
                                            stateViewModel.applyPostBookmarkState(selectedPost, saved)
                                        }
                                    }
                                }
                            },
                            onImageClick = { idx ->
                                viewerTarget = FeedImageViewerTarget(post = selectedPost, initialIndex = idx)
                            },
                            onOpenComments = { reelsCommentPostId = selectedPost.id },
                            onSharePost = { reelsSharePost = selectedPost },
                            onRequestDeletePost = {},
                            onChangeVisibility = { option ->
                                updateMyProfilePost(selectedPost.id) {
                                    it.copy(visibility = option.apiValue.uppercase())
                                }
                                stateViewModel.applyPostVisibilityState(selectedPost.id, option.apiValue)
                            },
                            onAuthorClick = { uid ->
                                detailPostId = null
                                onOpenUserProfile(uid)
                            },
                        )
                    }
                }
            }
        }
    }

    viewerTarget?.let { target ->
        FullScreenImageViewerDialog(
            post = target.post,
            initialIndex = target.initialIndex,
            engine = engine,
            imageLoader = feedImageLoader,
            isOwnPost = isOwnFeedPost(target.post, profile.id, profile.username),
            isDeletingPost = false,
            onDeletePost = { Result.success(Unit) },
            onDismiss = { viewerTarget = null },
        )
    }

    reelsViewerIds?.let { (startVideoId, videoIds) ->
        val liveVideos = remember(
            videoIds,
            myProfilePosts,
            stateViewModel.clipPosts,
            stateViewModel.feedPosts,
            stateViewModel.savedPosts,
            stateViewModel.likedPosts,
        ) {
            val byId = (
                stateViewModel.savedPosts +
                    stateViewModel.likedPosts +
                    stateViewModel.feedPosts +
                    stateViewModel.clipPosts +
                    myProfilePosts
                ).associateBy { it.id }
            videoIds.mapNotNull { byId[it] }
        }
        if (liveVideos.isEmpty()) {
            reelsViewerIds = null
        } else {
        Dialog(
            onDismissRequest = { reelsViewerIds = null },
            properties = DialogProperties(
                usePlatformDefaultWidth = false,
                decorFitsSystemWindows = false,
            ),
        ) {
            ConfigureEdgeToEdgeDialogWindow(isDarkBackground = true)
            BackHandler { reelsViewerIds = null }
            VerticalVideoFeedScreen(
                videoPosts = liveVideos.toImmutableList(),
                initialPostId = startVideoId,
                initialPositionMs = 0L,
                currentUserId = profile.id,
                currentUserUsername = profile.username,
                isDeletingPost = false,
                engine = engine,
                imageLoader = imageLoader,
                onToggleLike = { postItem ->
                    scope.launch {
                        stateViewModel.reactToPost(postItem, if (postItem.isLiked) null else "heart")
                            .onSuccess { authPost ->
                                updateMyProfilePost(authPost.id) {
                                    it.copy(
                                        isLiked = authPost.isLiked,
                                        likesCount = authPost.likesCount,
                                        userReaction = authPost.userReaction,
                                        reactionsCount = authPost.reactionsCount,
                                    )
                                }
                            }
                    }
                },
                onSelectReaction = { postItem, rx ->
                    scope.launch {
                        stateViewModel.reactToPost(postItem, rx.key).onSuccess { authPost ->
                            updateMyProfilePost(authPost.id) {
                                it.copy(
                                    isLiked = authPost.isLiked,
                                    likesCount = authPost.likesCount,
                                    userReaction = authPost.userReaction,
                                    reactionsCount = authPost.reactionsCount,
                                )
                            }
                        }
                    }
                },
                onToggleBookmark = { postItem ->
                    scope.launch(Dispatchers.IO) {
                        runCatching { engine.togglePostBookmark(postItem.id) }.onSuccess { saved ->
                            withContext(Dispatchers.Main) {
                                updateMyProfilePost(postItem.id) { it.copy(isBookmarked = saved) }
                                stateViewModel.applyPostBookmarkState(postItem, saved)
                            }
                        }
                    }
                },
                onOpenComments = { postItem -> reelsCommentPostId = postItem.id },
                onSharePost = { postItem -> reelsSharePost = postItem },
                onAuthorClick = { uid ->
                    reelsViewerIds = null
                    onOpenUserProfile(uid)
                },
                onDeletePost = { postItem ->
                    stateViewModel.deleteFeedPost(postItem, featureName = "Profile_Delete").onSuccess {
                        myProfilePosts = myProfilePosts.filterNot { it.id == postItem.id }
                    }
                },
                onDismiss = { _, _ -> reelsViewerIds = null },
            )
        }
        }
    }

    reelsCommentPost?.let { activePost ->
        CommentsBottomSheet(
            post = activePost,
            engine = engine,
            imageLoader = imageLoader,
            friends = stateViewModel.cachedFriends,
            onDismiss = { reelsCommentPostId = null },
            onAuthorClick = { uid ->
                reelsCommentPostId = null
                reelsViewerIds = null
                onOpenUserProfile(uid)
            },
            onCommentAdded = {
                updateMyProfilePost(activePost.id) { it.copy(commentsCount = it.commentsCount + 1) }
                stateViewModel.incrementPostCommentCount(activePost.id)
            },
            onCommentsCountSynced = { syncedCount ->
                updateMyProfilePost(activePost.id) { it.copy(commentsCount = syncedCount) }
                stateViewModel.setPostCommentCount(activePost.id, syncedCount)
            },
            onFetchComments = {
                stateViewModel.fetchCommentsDetailed(activePost.id)
                    .getOrNull()?.toImmutableList()
                    ?: engine.fetchPostComments(activePost.id).map { it.toUiModel() }.toImmutableList()
            },
            onCreateCommentWithParent = { content, parentId ->
                stateViewModel.createCommentDetailed(activePost.id, content, parentId)
                    .getOrNull()
                    ?: engine.createPostComment(activePost.id, content).toUiModel()
            },
            onReactComment = { comment, rxKey ->
                stateViewModel.reactToComment(comment, rxKey).getOrNull() ?: comment
            },
        )
    }

    reelsSharePost?.let { targetPost ->
        val shareActionItems = rememberPostShareActionItems(
            post = targetPost,
            engine = engine,
            onDismiss = { reelsSharePost = null },
            onReportClick = { reelsReportingPost = targetPost },
        )
        SharePostToFriendsBottomSheet(
            titleText = "Chia sẻ",
            previewLabel = buildPostShareSummaryLine(targetPost),
            engine = engine,
            imageLoader = imageLoader,
            cachedFriends = stateViewModel.cachedFriends,
            actionItems = shareActionItems,
            onSendToFriend = { friend ->
                withContext(Dispatchers.IO) {
                    runCatching {
                        val payload = buildPostShareMessagePayload(targetPost, engine)
                        engine.sendDirectMessage(
                            peerId = friend.userId,
                            messageType = "TEXT",
                            content = payload,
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
            onDismiss = { reelsSharePost = null },
        )
    }

    reelsReportingPost?.let { targetPost ->
        ReportBottomSheet(
            engine = engine,
            reportedUserId = targetPost.authorId,
            reportedDisplayName = targetPost.authorDisplayName.ifBlank { targetPost.authorUsername },
            targetType = if (!resolvePostVideoPath(targetPost).isNullOrBlank()) "public_video" else "public_post",
            onDismiss = { reelsReportingPost = null },
            onSubmitted = { msg ->
                reelsReportingPost = null
                reelsReportSuccessNotice = msg
            },
        )
    }

    reelsReportSuccessNotice?.let { notice ->
        AlertDialog(
            onDismissRequest = { reelsReportSuccessNotice = null },
            containerColor = MaterialTheme.colorScheme.surface,
            title = { Text("Đã gửi báo cáo") },
            text = { Text(notice) },
            confirmButton = {
                TextButton(onClick = { reelsReportSuccessNotice = null }) {
                    Text("Đóng")
                }
            },
        )
    }
}

@Composable
internal fun ProfilePostsAndVideosCarousels(
    posts: List<FeedPostUiModel>,
    isLoading: Boolean,
    emptyText: String,
    feedImageLoader: coil3.ImageLoader,
    onOpenPostDetail: (FeedPostUiModel) -> Unit,
    onOpenVideoReels: (clickedVideo: FeedPostUiModel, allVideos: List<FeedPostUiModel>) -> Unit,
) {
    val regularPosts = remember(posts) {
        posts.filter { resolvePostVideoPath(it).isNullOrBlank() }
    }
    val videoPosts = remember(posts) {
        posts.filter { !resolvePostVideoPath(it).isNullOrBlank() }
    }
    val context = androidx.compose.ui.platform.LocalContext.current

    when {
        isLoading -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(160.dp),
                contentAlignment = Alignment.Center,
            ) {
                MeyinLoadingIndicator(strokeWidth = 2.dp)
            }
        }
        posts.isEmpty() -> {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(32.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = emptyText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
        }
        else -> {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(vertical = 10.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Khu vực 1 (Trên) - Bài đăng (Horizontal Carousel thẻ tối giản)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Bài đăng (${regularPosts.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    if (regularPosts.isEmpty()) {
                        Text(
                            text = "Chưa có bài đăng nào.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    } else {
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            items(
                                items = regularPosts,
                                key = { "profile_post_${it.id}" },
                            ) { post ->
                                val timeLabel = remember(post.createdAt) { formatPostTimestamp(post.createdAt) }
                                val titleLine = remember(post.content) {
                                    post.content.lineSequence()
                                        .firstOrNull { it.isNotBlank() }
                                        ?.trim()
                                        .orEmpty()
                                        .ifBlank { "Bài viết" }
                                }
                                Surface(
                                    color = MaterialTheme.colorScheme.surface,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier
                                        .width(168.dp)
                                        .height(80.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onOpenPostDetail(post) },
                                ) {
                                    Column(
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .padding(10.dp),
                                        verticalArrangement = Arrangement.SpaceBetween,
                                    ) {
                                        Text(
                                            text = timeLabel.ifBlank { "Gần đây" },
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            text = titleLine,
                                            style = MaterialTheme.typography.bodySmall,
                                            fontWeight = FontWeight.SemiBold,
                                            color = MaterialTheme.colorScheme.onSurface,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                // Khu vực 2 (Dưới) - Video (Horizontal Carousel có thumbnail + mở thẳng Reels Player)
                Column(
                    modifier = Modifier.fillMaxWidth(),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = "Video (${videoPosts.size})",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                    if (videoPosts.isEmpty()) {
                        Text(
                            text = "Chưa có video nào.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = 16.dp),
                        )
                    } else {
                        val thumbDensity = androidx.compose.ui.platform.LocalDensity.current
                        val thumbWidthPx = remember(thumbDensity) {
                            with(thumbDensity) { 125.dp.roundToPx() }.coerceAtLeast(1)
                        }
                        val thumbHeightPx = remember(thumbDensity) {
                            with(thumbDensity) { 175.dp.roundToPx() }.coerceAtLeast(1)
                        }
                        LazyRow(
                            contentPadding = PaddingValues(horizontal = 16.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            items(
                                items = videoPosts,
                                key = { "profile_video_${it.id}" },
                            ) { videoPost ->
                                val thumbModel = remember(
                                    videoPost.id,
                                    videoPost.videoThumbnailUrl,
                                    videoPost.videoThumbnailMediaId,
                                    videoPost.imageUrls,
                                    videoPost.videoUrl,
                                    thumbWidthPx,
                                    thumbHeightPx,
                                ) {
                                    val thumbUrl = videoPost.videoThumbnailUrl?.trim()?.takeIf { it.isNotBlank() }
                                    val thumbMediaId = videoPost.videoThumbnailMediaId?.trim()?.takeIf { it.isNotBlank() }
                                    val fallbackImage = videoPost.imageUrls.firstOrNull()?.trim()?.takeIf { it.isNotBlank() }
                                    val videoPath = resolvePostVideoPath(videoPost)
                                    val resolvedData: Any? = when {
                                        thumbUrl != null -> when {
                                            thumbUrl.startsWith("file://") || thumbUrl.startsWith("content://") ->
                                                android.net.Uri.parse(thumbUrl)
                                            !thumbUrl.startsWith("http") && java.io.File(thumbUrl).exists() ->
                                                java.io.File(thumbUrl)
                                            else -> ProtectedRemoteImageModel(thumbUrl)
                                        }
                                        thumbMediaId != null -> EncryptedMediaModel(thumbMediaId)
                                        fallbackImage != null -> when {
                                            fallbackImage.startsWith("file://") || fallbackImage.startsWith("content://") ->
                                                android.net.Uri.parse(fallbackImage)
                                            !fallbackImage.startsWith("http") && java.io.File(fallbackImage).exists() ->
                                                java.io.File(fallbackImage)
                                            fallbackImage.startsWith("http") || fallbackImage.startsWith("/") ->
                                                ProtectedRemoteImageModel(fallbackImage)
                                            else -> EncryptedMediaModel(fallbackImage)
                                        }
                                        !videoPath.isNullOrBlank() -> when {
                                            videoPath.startsWith("file://") || videoPath.startsWith("content://") ->
                                                android.net.Uri.parse(videoPath)
                                            !videoPath.startsWith("http") && java.io.File(videoPath).exists() ->
                                                java.io.File(videoPath)
                                            else -> ProtectedRemoteImageModel(videoPath)
                                        }
                                        else -> null
                                    }
                                    val isVideoFrameFallback = thumbUrl == null &&
                                        thumbMediaId == null &&
                                        fallbackImage == null &&
                                        resolvedData != null
                                    resolvedData?.let { data ->
                                        ImageRequest.Builder(context)
                                            .data(data)
                                            .size(thumbWidthPx, thumbHeightPx)
                                            .precision(coil3.size.Precision.INEXACT)
                                            .memoryCacheKey("profile_vid_thumb_${videoPost.id}")
                                            .diskCacheKey("profile_vid_thumb_${videoPost.id}")
                                            .memoryCachePolicy(CachePolicy.ENABLED)
                                            .diskCachePolicy(CachePolicy.ENABLED)
                                            .apply {
                                                if (isVideoFrameFallback) {
                                                    decoderFactory(VideoFrameDecoder.Factory())
                                                    videoFrameMillis(1000)
                                                }
                                            }
                                            .build()
                                    }
                                }

                                Surface(
                                    color = MaterialTheme.colorScheme.surface,
                                    shape = RoundedCornerShape(12.dp),
                                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                                    modifier = Modifier
                                        .width(125.dp)
                                        .height(175.dp)
                                        .clip(RoundedCornerShape(12.dp))
                                        .clickable { onOpenVideoReels(videoPost, videoPosts) },
                                ) {
                                    Box(modifier = Modifier.fillMaxSize()) {
                                        if (thumbModel != null) {
                                            AsyncImage(
                                                model = thumbModel,
                                                imageLoader = feedImageLoader,
                                                contentDescription = videoPost.content.take(40),
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize(),
                                            )
                                        }
                                        Box(
                                            modifier = Modifier
                                                .fillMaxSize()
                                                .background(
                                                    Brush.verticalGradient(
                                                        colors = listOf(
                                                            Color.Transparent,
                                                            Color.Black.copy(alpha = 0.72f),
                                                        ),
                                                    ),
                                                ),
                                        )
                                        val caption = videoPost.content.lineSequence()
                                            .firstOrNull { it.isNotBlank() }
                                            ?.trim()
                                        val compactViews = remember(videoPost.viewsCount) {
                                            formatCompactVideoViews(videoPost.viewsCount)
                                        }
                                        val textShadow = androidx.compose.ui.graphics.Shadow(
                                            color = Color.Black.copy(alpha = 0.75f),
                                            offset = androidx.compose.ui.geometry.Offset(0f, 1f),
                                            blurRadius = 3f,
                                        )
                                        Column(
                                            modifier = Modifier
                                                .align(Alignment.BottomStart)
                                                .fillMaxWidth()
                                                .padding(horizontal = 8.dp, vertical = 8.dp),
                                            verticalArrangement = Arrangement.spacedBy(2.dp),
                                        ) {
                                            if (!caption.isNullOrBlank()) {
                                                Text(
                                                    text = caption,
                                                    style = MaterialTheme.typography.labelSmall.copy(shadow = textShadow),
                                                    color = Color.White,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                            Row(
                                                verticalAlignment = Alignment.CenterVertically,
                                                horizontalArrangement = Arrangement.spacedBy(3.dp),
                                            ) {
                                                Icon(
                                                    imageVector = Icons.Outlined.OutlinedPlayArrow,
                                                    contentDescription = "Lượt xem",
                                                    tint = Color.White,
                                                    modifier = Modifier.size(12.dp),
                                                )
                                                Text(
                                                    text = compactViews,
                                                    style = MaterialTheme.typography.labelSmall.copy(
                                                        fontSize = 11.sp,
                                                        fontWeight = FontWeight.SemiBold,
                                                        shadow = textShadow,
                                                    ),
                                                    color = Color.White,
                                                    maxLines = 1,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun formatCompactVideoViews(views: Long): String {
    val safe = views.coerceAtLeast(0L)
    return when {
        safe >= 1_000_000L -> String.format(java.util.Locale.US, "%.1fM", safe / 1_000_000.0).replace(".0M", "M")
        safe >= 1_000L -> String.format(java.util.Locale.US, "%.1fK", safe / 1_000.0).replace(".0K", "K")
        else -> safe.toString()
    }
}

@Composable
private fun AppInfoDialog(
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
private fun ProfileMenuSheetRow(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    title: String,
    onClick: () -> Unit,
) {
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        shape = RoundedCornerShape(14.dp),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .clickable(onClick = onClick),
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

private enum class ProfileMediaActionTarget {
    AVATAR,
    COVER,
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ProfileMediaOptionsBottomSheet(
    target: ProfileMediaActionTarget,
    hasImage: Boolean,
    onViewImage: () -> Unit,
    onPickNewImage: () -> Unit,
    onDismiss: () -> Unit,
) {
    val haptics = LocalSoulLinkHaptics.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
    val isAvatar = target == ProfileMediaActionTarget.AVATAR
    val viewLabel = if (isAvatar) "Xem ảnh đại diện" else "Xem ảnh bìa"
    val changeLabel = if (isAvatar) "Đổi ảnh đại diện" else "Đổi ảnh bìa"
    val emptyHint = if (isAvatar) "Bạn chưa cập nhật ảnh đại diện" else "Bạn chưa cập nhật ảnh bìa"

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        contentColor = MaterialTheme.colorScheme.onSurface,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 20.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Text(
                text = if (isAvatar) "Ảnh đại diện" else "Ảnh bìa cá nhân",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable(enabled = hasImage) {
                        haptics.onSegmentTick()
                        onViewImage()
                    },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Visibility,
                        contentDescription = null,
                        tint = if (hasImage) {
                            MaterialTheme.colorScheme.primary
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f)
                        },
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = viewLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (hasImage) {
                                MaterialTheme.colorScheme.onSurface
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)
                            },
                        )
                        if (!hasImage) {
                            Text(
                                text = emptyHint,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                }
            }

            Surface(
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                contentColor = MaterialTheme.colorScheme.onSurface,
                shape = RoundedCornerShape(16.dp),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(16.dp))
                    .clickable {
                        haptics.onSegmentTick()
                        onPickNewImage()
                    },
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.AddPhotoAlternate,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                    )
                    Text(
                        text = changeLabel,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                    )
                }
            }
        }
    }
}

@Composable
private fun ProfileFullScreenImageViewerDialog(
    title: String,
    imageUrl: String,
    imageLoader: coil3.ImageLoader,
    onDismiss: () -> Unit,
) {
    var scale by remember(imageUrl) { mutableFloatStateOf(1f) }
    var offsetX by remember(imageUrl) { mutableFloatStateOf(0f) }
    var offsetY by remember(imageUrl) { mutableFloatStateOf(0f) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }

    val model = remember(imageUrl) {
        when {
            imageUrl.startsWith("http") -> imageUrl
            imageUrl.startsWith("/uploads/") || imageUrl.startsWith("/media/") ->
                ProtectedRemoteImageModel(path = imageUrl)
            else -> EncryptedMediaModel(mediaId = imageUrl)
        }
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color.Black),
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .fillMaxSize()
                    .onSizeChanged { boxSize = it }
                    .pointerInput(imageUrl) {
                        detectTapGestures(
                            onDoubleTap = {
                                if (scale > 1.05f) {
                                    scale = 1f
                                    offsetX = 0f
                                    offsetY = 0f
                                } else {
                                    scale = 2.5f
                                    offsetX = 0f
                                    offsetY = 0f
                                }
                            },
                        )
                    }
                    .pointerInput(imageUrl, boxSize) {
                        detectTransformGestures { _, pan, zoom, _ ->
                            val nextScale = (scale * zoom).coerceIn(1f, 4f)
                            scale = nextScale
                            if (nextScale > 1.02f) {
                                val maxX = (boxSize.width * (nextScale - 1f)) / 2f
                                val maxY = (boxSize.height * (nextScale - 1f)) / 2f
                                offsetX = (offsetX + pan.x).coerceIn(-maxX, maxX)
                                offsetY = (offsetY + pan.y).coerceIn(-maxY, maxY)
                            } else {
                                scale = 1f
                                offsetX = 0f
                                offsetY = 0f
                            }
                        }
                    },
            ) {
                AsyncImage(
                    model = model,
                    imageLoader = imageLoader,
                    contentDescription = title,
                    contentScale = ContentScale.Fit,
                    modifier = Modifier
                        .fillMaxSize()
                        .graphicsLayer {
                            scaleX = scale
                            scaleY = scale
                            translationX = offsetX
                            translationY = offsetY
                        },
                )
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .align(Alignment.TopCenter)
                    .background(Color.Black.copy(alpha = 0.56f))
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                IconButton(
                    onClick = onDismiss,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(CircleShape)
                        .background(Color.White.copy(alpha = 0.16f)),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "Đóng",
                        tint = Color.White,
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ProSellerApplyBottomSheet(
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
private fun BugReportModalBottomSheet(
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
                                        val savedRes = runCatching {
                                            engine.setUserContactMetadata(userStorageKey, phoneInput, candidate)
                                        }
                                        savedRes.onSuccess { saved ->
                                            onEmailSaved(saved.email)
                                            showQuickEmailEditor = false
                                            haptics.onPinUnlockSuccess()
                                            feedbackMessage = "Đã lưu Email cá nhân: ${saved.email}"
                                            feedbackIsError = false
                                        }.onFailure { err ->
                                            quickEmailError = err.message ?: "Không thể lưu Email."
                                            haptics.onPinUnlockError()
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

private fun prepareBugReportShareUris(context: Context, sourceUris: List<Uri>): List<Uri> {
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

@Composable
internal fun SquareImageCropAndPreviewDialog(
    uri: Uri,
    title: String,
    confirmButtonText: String,
    previewName: String = "",
    previewHandle: String = "",
    isCircularMask: Boolean = true,
    isUploading: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (NormalizedCropRect) -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current

    val previewBitmap by produceState<Bitmap?>(initialValue = null, key1 = uri) {
        value = ImageFilterProcessor.loadPreviewBitmap(context, uri, maxDimension = 1600)
    }
    var zoom by remember(uri) { mutableFloatStateOf(1f) }
    var offsetX by remember(uri) { mutableFloatStateOf(0f) }
    var offsetY by remember(uri) { mutableFloatStateOf(0f) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }
    var isPreviewStep by remember(uri) { mutableStateOf(false) }
    var pendingCropRect by remember(uri) { mutableStateOf<NormalizedCropRect?>(null) }
    var croppedPreviewBitmap by remember(uri) { mutableStateOf<Bitmap?>(null) }

    DisposableEffect(uri) {
        onDispose {
            croppedPreviewBitmap?.let { if (!it.isRecycled) it.recycle() }
            croppedPreviewBitmap = null
        }
    }

    fun applyClampedTransform(nextZoom: Float, nextX: Float, nextY: Float) {
        val clampedZoom = nextZoom.coerceIn(1f, 4f)
        val bmp = previewBitmap
        if (bmp != null && boxSize.width > 0 && boxSize.height > 0) {
            val (maxX, maxY) = ImageFilterProcessor.computeViewportPanBounds(
                imageWidth = bmp.width,
                imageHeight = bmp.height,
                viewportWidth = boxSize.width.toFloat(),
                viewportHeight = boxSize.height.toFloat(),
                zoom = clampedZoom,
            )
            zoom = clampedZoom
            offsetX = nextX.coerceIn(-maxX, maxX)
            offsetY = nextY.coerceIn(-maxY, maxY)
        } else {
            zoom = clampedZoom
            offsetX = nextX
            offsetY = nextY
        }
    }

    Dialog(
        onDismissRequest = { if (!isUploading) onDismiss() },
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
                            imageVector = Icons.Default.CameraAlt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = if (isPreviewStep) "Xem trước kết quả" else title,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    IconButton(
                        onClick = { if (!isUploading) onDismiss() },
                        enabled = !isUploading,
                    ) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "Đóng")
                    }
                }

                if (!isPreviewStep) {
                    Text(
                        text = "Kéo hoặc chụm 2 ngón tay để phóng to và căn chỉnh vùng hiển thị chính xác.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )

                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(1f)
                            .clip(RoundedCornerShape(16.dp))
                            .clipToBounds()
                            .background(Color.Black)
                            .onSizeChanged { newSize ->
                                boxSize = newSize
                                applyClampedTransform(zoom, offsetX, offsetY)
                            }
                            .pointerInput(uri, previewBitmap, boxSize) {
                                detectTransformGestures { _, pan, gestureZoom, _ ->
                                    val nextZoom = (zoom * gestureZoom).coerceIn(1f, 4f)
                                    applyClampedTransform(
                                        nextZoom = nextZoom,
                                        nextX = offsetX + pan.x,
                                        nextY = offsetY + pan.y,
                                    )
                                }
                            },
                    ) {
                        val bmp = previewBitmap
                        if (bmp != null) {
                            Image(
                                bitmap = bmp.asImageBitmap(),
                                contentDescription = "Căn chỉnh vùng cắt",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer {
                                        scaleX = zoom
                                        scaleY = zoom
                                        translationX = offsetX
                                        translationY = offsetY
                                    },
                            )
                            Canvas(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen },
                            ) {
                                drawRect(Color.Black.copy(alpha = 0.56f))
                                if (isCircularMask) {
                                    val r = size.minDimension / 2f
                                    drawCircle(
                                        color = Color.Transparent,
                                        radius = r,
                                        center = center,
                                        blendMode = BlendMode.Clear,
                                    )
                                    drawCircle(
                                        color = Color.White.copy(alpha = 0.9f),
                                        radius = r,
                                        center = center,
                                        style = Stroke(width = 1.5.dp.toPx()),
                                    )
                                } else {
                                    val pad = 8.dp.toPx()
                                    val side = (size.minDimension - pad * 2f).coerceAtLeast(1f)
                                    val left = (size.width - side) / 2f
                                    val top = (size.height - side) / 2f
                                    val corner = androidx.compose.ui.geometry.CornerRadius(20.dp.toPx())
                                    drawRoundRect(
                                        color = Color.Transparent,
                                        topLeft = Offset(left, top),
                                        size = androidx.compose.ui.geometry.Size(side, side),
                                        cornerRadius = corner,
                                        blendMode = BlendMode.Clear,
                                    )
                                    drawRoundRect(
                                        color = Color.White.copy(alpha = 0.9f),
                                        topLeft = Offset(left, top),
                                        size = androidx.compose.ui.geometry.Size(side, side),
                                        cornerRadius = corner,
                                        style = Stroke(width = 1.5.dp.toPx()),
                                    )
                                }
                            }
                        } else {
                            DoffZuckRefreshIndicator(size = 36.dp)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        Text(
                            text = "Thu phóng",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Slider(
                            value = zoom,
                            onValueChange = { nextZoom ->
                                applyClampedTransform(nextZoom, offsetX, offsetY)
                            },
                            valueRange = 1f..4f,
                            enabled = !isUploading && previewBitmap != null,
                            modifier = Modifier.weight(1f),
                        )
                        TextButton(
                            onClick = { applyClampedTransform(1f, 0f, 0f) },
                            enabled = !isUploading && (zoom > 1.01f || offsetX != 0f || offsetY != 0f),
                            contentPadding = PaddingValues(horizontal = 6.dp, vertical = 2.dp),
                        ) {
                            Text("Đặt lại", style = MaterialTheme.typography.labelMedium)
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    ) {
                        OutlinedButton(
                            onClick = onDismiss,
                            enabled = !isUploading,
                        ) {
                            Text("Hủy")
                        }
                        Button(
                            onClick = {
                                val bmp = previewBitmap ?: return@Button
                                haptics.onSegmentTick()
                                val rect = ImageFilterProcessor.computeViewportNormalizedCropRect(
                                    imageWidth = bmp.width,
                                    imageHeight = bmp.height,
                                    viewportWidth = boxSize.width.coerceAtLeast(1).toFloat(),
                                    viewportHeight = boxSize.height.coerceAtLeast(1).toFloat(),
                                    zoom = zoom,
                                    offsetX = offsetX,
                                    offsetY = offsetY,
                                )
                                val nextPreview = ImageFilterProcessor.cropBitmapByNormalizedRect(
                                    source = bmp,
                                    cropRect = rect,
                                    maxOutDimension = 720,
                                )
                                croppedPreviewBitmap?.let { old -> if (!old.isRecycled && old !== nextPreview) old.recycle() }
                                croppedPreviewBitmap = nextPreview
                                pendingCropRect = rect
                                isPreviewStep = true
                            },
                            enabled = !isUploading && previewBitmap != null && boxSize.width > 0,
                        ) {
                            Text("Xem trước")
                        }
                    }
                } else {
                    val previewOut = croppedPreviewBitmap
                    Column(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(14.dp),
                    ) {
                        if (previewOut != null) {
                            Image(
                                bitmap = previewOut.asImageBitmap(),
                                contentDescription = "Ảnh sau khi cắt",
                                contentScale = ContentScale.Crop,
                                modifier = Modifier
                                    .size(164.dp)
                                    .clip(if (isCircularMask) CircleShape else RoundedCornerShape(22.dp))
                                    .border(
                                        2.dp,
                                        MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                                        if (isCircularMask) CircleShape else RoundedCornerShape(22.dp),
                                    ),
                            )
                            if (previewName.isNotBlank()) {
                                Surface(
                                    shape = RoundedCornerShape(16.dp),
                                    color = MaterialTheme.colorScheme.surfaceContainer,
                                    border = BorderStroke(0.5.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f)),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Row(
                                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                                    ) {
                                        Image(
                                            bitmap = previewOut.asImageBitmap(),
                                            contentDescription = null,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier
                                                .size(44.dp)
                                                .clip(if (isCircularMask) CircleShape else RoundedCornerShape(10.dp)),
                                        )
                                        Column(modifier = Modifier.weight(1f)) {
                                            Text(
                                                text = previewName,
                                                style = MaterialTheme.typography.titleSmall,
                                                fontWeight = FontWeight.Bold,
                                                maxLines = 1,
                                                overflow = TextOverflow.Ellipsis,
                                            )
                                            if (previewHandle.isNotBlank()) {
                                                Text(
                                                    text = previewHandle,
                                                    style = MaterialTheme.typography.labelSmall,
                                                    color = MaterialTheme.colorScheme.primary,
                                                    maxLines = 1,
                                                    overflow = TextOverflow.Ellipsis,
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        Text(
                            text = "Ảnh lưu lên máy chủ sẽ khớp 100% khung xem trước này.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            textAlign = TextAlign.Center,
                        )
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                    ) {
                        OutlinedButton(
                            onClick = { isPreviewStep = false },
                            enabled = !isUploading,
                        ) {
                            Text("Chỉnh lại")
                        }
                        Button(
                            onClick = {
                                val rect = pendingCropRect ?: return@Button
                                haptics.onSegmentTick()
                                onConfirm(rect)
                            },
                            enabled = !isUploading && pendingCropRect != null,
                        ) {
                            if (isUploading) {
                                MeyinLoadingIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp,
                                    color = MaterialTheme.colorScheme.onPrimary,
                                )
                                Spacer(modifier = Modifier.width(8.dp))
                            }
                            Text(if (isUploading) "Đang lưu..." else confirmButtonText)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun CoverPhotoCropDialog(
    uri: Uri,
    isUploading: Boolean,
    onDismiss: () -> Unit,
    onConfirm: (NormalizedCropRect) -> Unit,
) {
    val context = LocalContext.current
    val haptics = LocalSoulLinkHaptics.current

    val previewBitmap by produceState<Bitmap?>(initialValue = null, key1 = uri) {
        value = ImageFilterProcessor.loadPreviewBitmap(context, uri, maxDimension = 1600)
    }
    var zoom by remember(uri) { mutableFloatStateOf(1f) }
    var offsetX by remember(uri) { mutableFloatStateOf(0f) }
    var offsetY by remember(uri) { mutableFloatStateOf(0f) }
    var boxSize by remember { mutableStateOf(IntSize.Zero) }

    fun applyClampedCoverTransform(nextZoom: Float, nextX: Float, nextY: Float) {
        val clampedZoom = nextZoom.coerceIn(1f, 3f)
        val bmp = previewBitmap
        if (bmp != null && boxSize.width > 0 && boxSize.height > 0) {
            val (maxX, maxY) = ImageFilterProcessor.computeViewportPanBounds(
                imageWidth = bmp.width,
                imageHeight = bmp.height,
                viewportWidth = boxSize.width.toFloat(),
                viewportHeight = boxSize.height.toFloat(),
                zoom = clampedZoom,
            )
            zoom = clampedZoom
            offsetX = nextX.coerceIn(-maxX, maxX)
            offsetY = nextY.coerceIn(-maxY, maxY)
        } else {
            zoom = clampedZoom
            offsetX = nextX
            offsetY = nextY
        }
    }

    Dialog(
        onDismissRequest = { if (!isUploading) onDismiss() },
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
                            imageVector = Icons.Default.CameraAlt,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "Cắt & Xem trước Ảnh bìa",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    IconButton(
                        onClick = { if (!isUploading) onDismiss() },
                        enabled = !isUploading,
                    ) {
                        Icon(imageVector = Icons.Default.Close, contentDescription = "Đóng")
                    }
                }

                Text(
                    text = "Kéo ảnh để căn khung 16:9 hoặc phóng to để chọn vùng hiển thị đẹp nhất.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )

                Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(RoundedCornerShape(16.dp))
                        .clipToBounds()
                        .background(MaterialTheme.colorScheme.surfaceContainerHighest)
                        .border(
                            1.dp,
                            MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f),
                            RoundedCornerShape(16.dp),
                        )
                        .onSizeChanged { newSize ->
                            boxSize = newSize
                            applyClampedCoverTransform(zoom, offsetX, offsetY)
                        }
                        .pointerInput(uri, previewBitmap, boxSize) {
                            detectTransformGestures { _, pan, gestureZoom, _ ->
                                applyClampedCoverTransform(
                                    nextZoom = (zoom * gestureZoom).coerceIn(1f, 3f),
                                    nextX = offsetX + pan.x,
                                    nextY = offsetY + pan.y,
                                )
                            }
                        },
                ) {
                    val bmp = previewBitmap
                    if (bmp != null) {
                        Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Xem trước ảnh bìa",
                            contentScale = ContentScale.Crop,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = zoom
                                    scaleY = zoom
                                    translationX = offsetX
                                    translationY = offsetY
                                },
                        )
                    } else {
                        DoffZuckRefreshIndicator(size = 36.dp)
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Text(
                        text = "Thu phóng",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Slider(
                        value = zoom,
                        onValueChange = { nextZoom -> applyClampedCoverTransform(nextZoom, offsetX, offsetY) },
                        valueRange = 1f..3f,
                        enabled = !isUploading && previewBitmap != null,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = "${"%.1f".format(zoom)}x",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp, Alignment.End),
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        enabled = !isUploading,
                    ) {
                        Text("Hủy")
                    }
                    Button(
                        onClick = {
                            val bmp = previewBitmap ?: return@Button
                            haptics.onSegmentTick()
                            val rect = ImageFilterProcessor.computeViewportNormalizedCropRect(
                                imageWidth = bmp.width,
                                imageHeight = bmp.height,
                                viewportWidth = boxSize.width.coerceAtLeast(1).toFloat(),
                                viewportHeight = boxSize.height.coerceAtLeast(1).toFloat(),
                                zoom = zoom,
                                offsetX = offsetX,
                                offsetY = offsetY,
                            )
                            onConfirm(rect)
                        },
                        enabled = !isUploading && previewBitmap != null && boxSize.width > 0,
                    ) {
                        if (isUploading) {
                            MeyinLoadingIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary,
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                        }
                        Text(if (isUploading) "Đang tải lên..." else "Lưu ảnh bìa")
                    }
                }
            }
        }
    }
}

/**
 * Màn hình con chuyên biệt "Cài đặt & Bảo mật" nằm lồng bên trong tab Hồ sơ:
 * - Ẩn thanh menu đáy khi mở để tối ưu không gian thao tác, có nút Back trên TopAppBar và BackHandler.
 * - Sắp xếp gọn gàng thành 3 nhóm thẻ tách biệt hoàn toàn với thông tin hiển thị công khai:
 *   1. **Nhóm 1: Thông tin liên hệ & Xác thực** (SĐT, Email, Xác thực QR CCCD)
 *   2. **Nhóm 2: Quyền riêng tư & Khóa ứng dụng** (Trang cá nhân riêng tư, Đổi mật khẩu, Mã PIN, Sinh trắc học, Khóa E2EE)
 *   3. **Nhóm 3: Tùy chỉnh & Phiên đăng nhập** (Chất lượng hiển thị, Thiết bị, Chạy nền, Bộ nhớ đệm, Khóa PIN ngay, Đăng xuất)
 */
@Composable
private fun ProfileSettingsSubScreen(
    engine: SoulLinkEngine,
    status: CoreStatusDto,
    profile: UserProfileUiModel,
    themeMode: ThemeMode = ThemeMode.DARK,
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
    val sensitiveLockInstant = remember(profile.id) {
        DeviceFingerprintProvider.parseIsoInstant(engine.getSensitiveChangeLockedUntil())
    }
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
                            val savedRes = runCatching {
                                engine.setUserContactMetadata(userStorageKey, phoneInput, emailInput)
                            }
                            savedRes.onSuccess { saved ->
                                onProfileUpdated(
                                    profile.copy(
                                        phoneNumber = saved.phoneNumber,
                                        email = saved.email,
                                    )
                                )
                                haptics.onPinUnlockSuccess()
                                contactFeedback = "Đã lưu thông tin liên hệ an toàn trên thiết bị!"
                                contactFeedbackIsError = false
                            }.onFailure { err ->
                                haptics.onPinUnlockError()
                                contactFeedback = err.message ?: "Không thể lưu thông tin liên hệ."
                                contactFeedbackIsError = true
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Save,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Text("Lưu thông tin liên hệ")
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
                                    "Trạng thái: Đã xác thực Người dùng thực (SHA-256). Tài khoản của bạn đã có huy hiệu xanh Người dùng thực, giúp tăng độ tin cậy khi mua bán và kết nối bạn bè."
                                } else {
                                    "Quét nhanh mã QR trên thẻ CCCD gắn chip (ML Kit + băm SHA-256 trên RAM) để nhận huy hiệu \"Người dùng thực\". Không lưu ảnh hay số CCCD gốc."
                                },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )

                            if (sensitiveLockInstant != null && isSensitiveLocked) {
                                Surface(
                                    color = MaterialTheme.colorScheme.errorContainer,
                                    shape = RoundedCornerShape(12.dp),
                                    modifier = Modifier.fillMaxWidth(),
                                ) {
                                    Text(
                                        text = "Bảo vệ thiết bị mới: Đang đóng băng thao tác nhạy cảm (còn ${DeviceFingerprintProvider.formatRemainingDuration(sensitiveLockInstant)} · mở lúc ${DeviceFingerprintProvider.formatLocalUnlockTime(sensitiveLockInstant)}). Không thể đổi mật khẩu, @handle hoặc gỡ/đổi CCCD.",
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
                                                    endpointOrSource = "$baseUrl/api/v1/users/privacy",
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
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Giao diện ứng dụng",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = themeMode.subtitle,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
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
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(
                            modifier = Modifier
                                .weight(1f)
                                .padding(end = 12.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "Hình trong hình (PiP) tự động",
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            Text(
                                text = "Thu nhỏ video khi thoát app",
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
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
                subtitle = {
                    Text(
                        text = "Liên hệ, xác thực, khóa ứng dụng & hệ thống",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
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
                            PinManagementMode.CREATE -> "Đã tạo mã PIN 4 số (SHA-256) và bật tự động khóa!"
                            PinManagementMode.CHANGE -> "Đã đổi mã PIN mới (băm SHA-256) thành công!"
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
            networkStatus = liveNetworkStatus,
            onSelectPreference = { nextPref ->
                haptics.onSegmentTick()
                NetworkStateMonitor.setQualityPreference(context, nextPref)
            },
            onRetestSpeed = {
                haptics.onSegmentTick()
                NetworkStateMonitor.triggerManualSpeedTest(context)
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

@Composable
private fun ActiveDevicesDialog(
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
private fun ShareProfileBottomSheet(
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

private fun saveQrPngToGallery(context: Context, pngBytes: ByteArray, handle: String) {
    val safeHandle = handle.replace(Regex("[^A-Za-z0-9_-]"), "_").ifBlank { "profile" }
    val filename = "SoulLink_QR_${safeHandle}_${System.currentTimeMillis()}.png"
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

@Composable
private fun SecurityActionRow(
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
private fun ChangePasswordDialog(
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
private fun E2eeKeyManagementDialog(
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
private fun DataQualityPreferenceDialog(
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

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AccountSwitcherModalBottomSheet(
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
private fun SavedAccountSwitcherCard(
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
