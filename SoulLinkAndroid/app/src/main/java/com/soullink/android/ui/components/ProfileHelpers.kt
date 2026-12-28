package com.soullink.android.ui.components

import android.content.Context
import android.content.SharedPreferences
import java.time.Instant
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
import uniffi.soullink_core.PinAutoLockTimeout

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

