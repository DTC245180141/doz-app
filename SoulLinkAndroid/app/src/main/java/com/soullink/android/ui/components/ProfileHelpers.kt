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

internal fun formatHandleCooldownVietnamTime(isoRaw: String?): String? {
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

internal fun parseHandleUpdateError(err: Throwable): Pair<String, String?> {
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
            "Tài khoản đang trong thời gian bảo vệ 7 ngày do đăng nhập từ thiết bị mới. Bạn có thể đổi tên người dùng lại vào $formattedVnTime (giờ Việt Nam)."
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
            "Bạn chỉ có thể đổi tên người dùng 7 ngày một lần. Có thể đổi lại vào $formattedVnTime (giờ Việt Nam)."
        } else {
            "Bạn chỉ có thể đổi tên người dùng 7 ngày một lần. Vui lòng thử lại sau."
        }
        return msg to unlockIso
    }

    val cleaned = rawDetail
        .replace(UNLOCK_AT_BRACKET_REGEX, "")
        .replace(Regex("^API error \\([^)]*\\):\\s*", RegexOption.IGNORE_CASE), "")
        .replace(Regex("^HTTP \\d{3}[^:]*:\\s*", RegexOption.IGNORE_CASE), "")
        .trim()
        .ifBlank { "Không thể cập nhật tên người dùng. Vui lòng thử lại." }
    return cleaned to null
}

internal val SESSION_LAST_ACTIVE_FORMATTER: java.time.format.DateTimeFormatter =
    java.time.format.DateTimeFormatter.ofPattern("HH:mm · dd/MM/yyyy")

internal fun PinAutoLockTimeout.displayLabel(): String = when (this) {
    PinAutoLockTimeout.IMMEDIATE -> "Khóa ngay"
    PinAutoLockTimeout.ONE_MINUTE -> "Sau 1 phút"
    PinAutoLockTimeout.FIVE_MINUTES -> "Sau 5 phút"
}

internal const val MAX_SAVED_DEVICE_ACCOUNTS = 3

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

