package com.soullink.android.security

import android.annotation.SuppressLint
import android.content.Context
import android.media.MediaDrm
import android.os.Build
import android.provider.Settings
import com.soullink.android.ui.preferences.SoulLinkPreferences
import java.security.MessageDigest
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.UUID

/**
 * Tạo và lưu cache trong RAM mã định danh thiết bị bền vững (`device_fingerprint`),
 * kết hợp `Settings.Secure.ANDROID_ID` và Widevine `MediaDrm` Unique Device ID rồi băm SHA-256.
 * Giá trị này không thay đổi khi gỡ và cài lại ứng dụng.
 */
object DeviceFingerprintProvider {
    private val WIDEVINE_UUID = UUID(-0x121074568629b532L, -0x5c37d8232ae2de13L)
    private val UNLOCK_AT_REGEX = Regex("""\[unlock_at=([^\]]+)\]""")
    private val LOCAL_TIME_FORMATTER =
        DateTimeFormatter.ofPattern("HH:mm · dd/MM/yyyy").withZone(ZoneId.systemDefault())

    @Volatile
    private var cachedFingerprint: String? = null

    @SuppressLint("HardwareIds")
    fun getFingerprint(context: Context): String {
        cachedFingerprint?.let { return it }
        synchronized(this) {
            cachedFingerprint?.let { return it }
            val appCtx = context.applicationContext
            SoulLinkPreferences.getPersistedDeviceId(appCtx)?.let { persisted ->
                cachedFingerprint = persisted
                return persisted
            }
            val androidId = runCatching {
                Settings.Secure.getString(appCtx.contentResolver, Settings.Secure.ANDROID_ID)
            }.getOrNull().orEmpty().trim()

            val widevineIdHex = readWidevineUniqueIdHex()
            val seed = buildString {
                append("dz_fp_v1|")
                append(androidId.ifEmpty { "no_android_id" })
                append('|')
                append(widevineIdHex.ifEmpty { "${Build.BRAND}:${Build.MODEL}:${Build.DEVICE}" })
            }
            val digest = MessageDigest.getInstance("SHA-256").digest(seed.toByteArray(Charsets.UTF_8))
            val hex = digest.joinToString(separator = "") { b -> "%02x".format(b) }
            SoulLinkPreferences.setPersistedDeviceId(appCtx, hex)
            cachedFingerprint = hex
            return hex
        }
    }

    private fun readWidevineUniqueIdHex(): String {
        var drm: MediaDrm? = null
        return try {
            drm = MediaDrm(WIDEVINE_UUID)
            val bytes = drm.getPropertyByteArray(MediaDrm.PROPERTY_DEVICE_UNIQUE_ID)
            bytes.joinToString(separator = "") { b -> "%02x".format(b) }
        } catch (_: Throwable) {
            ""
        } finally {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                runCatching { drm?.close() }
            } else {
                @Suppress("DEPRECATION")
                runCatching { drm?.release() }
            }
        }
    }

    fun extractUnlockAtFromError(rawMessage: String?): Instant? {
        val msg = rawMessage.orEmpty()
        val match = UNLOCK_AT_REGEX.find(msg) ?: return null
        return parseIsoInstant(match.groupValues.getOrNull(1))
    }

    fun parseIsoInstant(iso: String?): Instant? {
        val trimmed = iso?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        return runCatching { Instant.parse(trimmed) }.getOrNull()
    }

    fun formatRemainingDuration(unlockAt: Instant): String {
        val now = Instant.now()
        if (!unlockAt.isAfter(now)) return "0 phút"
        val totalMinutes = Duration.between(now, unlockAt).toMinutes().coerceAtLeast(1)
        val days = totalMinutes / (24 * 60)
        val hours = (totalMinutes % (24 * 60)) / 60
        val minutes = totalMinutes % 60
        return when {
            days > 0 -> "$days ngày $hours giờ"
            hours > 0 -> "$hours giờ $minutes phút"
            else -> "$minutes phút"
        }
    }

    fun formatLocalUnlockTime(unlockAt: Instant): String = LOCAL_TIME_FORMATTER.format(unlockAt)
}
