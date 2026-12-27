package com.soullink.android.ui.preferences

import android.content.Context
import android.util.Base64
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.soullink.android.ui.legal.TermsContent
import com.soullink.android.ui.media.DataQualityPreference
import com.soullink.android.ui.theme.CoupleThemeAccent
import com.soullink.android.ui.theme.ThemeMode
import java.io.File
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext
import uniffi.soullink_core.PinSecurityStateRecord
import uniffi.soullink_core.SoulLinkEngine
import uniffi.soullink_core.UserContactMetadataRecord

/**
 * Persistent lightweight UI preferences & one-time legacy PIN migrator for SoulLink:
 * - `DynamicColor` and `CoupleThemeAccent` (OLED Pure Black Dark Mode enforced).
 * - Dynamic Backend Server URL override.
 * - One-time migration of legacy AndroidKeyStore/DataStore PIN metadata into Rust Core SQLite.
 * - User contact metadata (Phone number & RFC-valid Email per user).
 */
object SoulLinkPreferences {
    private const val PREFS_NAME = "soullink_preferences"
    private const val KEY_THEME_MODE = "theme_mode"
    private const val KEY_DYNAMIC_COLOR = "dynamic_color_enabled"
    private const val KEY_AUTO_PIP_ENABLED = "auto_pip_enabled"
    private const val KEY_COUPLE_ACCENT = "couple_accent_id"
    private const val KEY_CUSTOM_SERVER_URL = "custom_server_url"
    private const val KEY_APPLIED_DEFAULT_URL = "applied_default_server_url"
    private const val KEY_PIN_SHA256 = "pin_lock_sha256"
    private const val KEY_HAS_CUSTOM_PIN = "has_custom_pin"
    private const val KEY_AUTO_LOCK_ENABLED = "pin_auto_lock_enabled"
    private const val KEY_AUTO_LOCK_TIMEOUT = "pin_auto_lock_timeout"
    private const val KEY_BIOMETRIC_UNLOCK_ENABLED = "pin_biometric_unlock_enabled"
    private const val KEY_LAST_UNLOCKED_BG_ELAPSED_MS = "pin_last_unlocked_bg_elapsed_ms"
    private const val KEY_WAS_LOCKED_ON_EXIT = "pin_was_locked_on_exit"
    private const val KEY_BATTERY_OPT_PROMPT_DISMISSED = "battery_opt_prompt_dismissed"
    private const val KEY_DATA_QUALITY_PREFERENCE = "data_quality_preference"
    private const val KEY_PERSISTED_DEVICE_ID = "persisted_device_fingerprint_id"
    const val DEFAULT_BACKEND_URL = "https://api.duanlqd.tech"

    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val PIN_KEYSTORE_ALIAS = "soullink_pin_seal_key_v1"
    private const val GCM_TAG_BITS = 128

    private val DS_KEY_SEALED_PIN_SHA256 = stringPreferencesKey("sealed_pin_sha256")
    private val DS_KEY_HAS_PIN = booleanPreferencesKey("has_custom_pin")
    private val DS_KEY_AUTO_LOCK = booleanPreferencesKey("auto_lock_on_exit")
    private val DS_KEY_AUTO_LOCK_TIMEOUT = stringPreferencesKey("auto_lock_timeout")
    private val DS_KEY_BIOMETRIC_UNLOCK = booleanPreferencesKey("biometric_unlock_enabled")
    private val DS_KEY_ACCEPTED_TERMS_VERSION = stringPreferencesKey("accepted_terms_version")

    @Volatile
    private var pinDataStoreInstance: DataStore<Preferences>? = null

    @Volatile
    private var termsDataStoreInstance: DataStore<Preferences>? = null

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun pinDataStore(context: Context): DataStore<Preferences> {
        pinDataStoreInstance?.let { return it }
        return synchronized(this) {
            pinDataStoreInstance ?: PreferenceDataStoreFactory.create(
                produceFile = {
                    val dir = File(context.applicationContext.filesDir, "datastore")
                    if (!dir.exists()) dir.mkdirs()
                    File(dir, "soullink_pin_security.preferences_pb")
                },
            ).also { pinDataStoreInstance = it }
        }
    }

    fun getThemeMode(context: Context): ThemeMode {
        val raw = prefs(context).getString(KEY_THEME_MODE, ThemeMode.SYSTEM.id)
        return ThemeMode.fromId(raw)
    }

    fun setThemeMode(context: Context, mode: ThemeMode) {
        prefs(context).edit().putString(KEY_THEME_MODE, mode.id).apply()
    }

    fun isDynamicColorEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_DYNAMIC_COLOR, false)

    fun setDynamicColorEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_DYNAMIC_COLOR, enabled).apply()
    }

    fun isAutoPipEnabled(context: Context): Boolean =
        prefs(context).getBoolean(KEY_AUTO_PIP_ENABLED, false)

    fun setAutoPipEnabled(context: Context, enabled: Boolean) {
        prefs(context).edit().putBoolean(KEY_AUTO_PIP_ENABLED, enabled).apply()
    }

    fun getCoupleAccent(context: Context): CoupleThemeAccent {
        val raw = prefs(context).getString(KEY_COUPLE_ACCENT, CoupleThemeAccent.ROSE.id)
        return CoupleThemeAccent.fromId(raw)
    }

    fun setCoupleAccent(context: Context, accent: CoupleThemeAccent) {
        prefs(context).edit().putString(KEY_COUPLE_ACCENT, accent.id).apply()
    }

    fun normalizeServerUrlOrDefault(rawUrl: String?): String {
        val saved = rawUrl.orEmpty().trim().trimEnd('/')
        val lower = saved.lowercase()
        val isLegacyOrLocal = lower.isEmpty() ||
            lower.contains("127.0.0.1") ||
            lower.contains("10.0.2.2") ||
            lower.contains("localhost") ||
            lower.contains(".trycloudflare.com")
        return if (isLegacyOrLocal) DEFAULT_BACKEND_URL else saved
    }

    fun getCustomServerUrl(context: Context): String {
        val sp = prefs(context)
        val saved = sp.getString(KEY_CUSTOM_SERVER_URL, "")?.trim().orEmpty()
        val normalized = normalizeServerUrlOrDefault(saved)
        if (normalized != saved) {
            sp.edit()
                .putString(KEY_CUSTOM_SERVER_URL, normalized)
                .putString(KEY_APPLIED_DEFAULT_URL, DEFAULT_BACKEND_URL)
                .apply()
        }
        return normalized
    }

    fun setCustomServerUrl(context: Context, url: String) {
        prefs(context).edit()
            .putString(KEY_CUSTOM_SERVER_URL, url.trim().trimEnd('/'))
            .putString(KEY_APPLIED_DEFAULT_URL, DEFAULT_BACKEND_URL)
            .apply()
    }

    private fun unsealLegacyHash(payload: String?): String? {
        if (payload.isNullOrBlank()) return null
        if (payload.startsWith("sha:")) {
            return payload.removePrefix("sha:").takeIf { it.length == 64 }
        }
        if (payload.startsWith("v1:")) {
            val parts = payload.split(":")
            if (parts.size != 3) return null
            return runCatching {
                val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
                val key = ks.getKey(PIN_KEYSTORE_ALIAS, null) as? SecretKey ?: return@runCatching null
                val iv = Base64.decode(parts[1], Base64.NO_WRAP)
                val ct = Base64.decode(parts[2], Base64.NO_WRAP)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
                String(cipher.doFinal(ct), Charsets.UTF_8)
            }.getOrNull()
        }
        return payload.takeIf { it.length == 64 }
    }

    /**
     * Quick synchronous fallback strictly used before the one-time legacy PIN migration completes.
     */
    fun hasLegacyCustomPinQuickCheck(context: Context): Boolean {
        val sp = prefs(context)
        return sp.getBoolean(KEY_HAS_CUSTOM_PIN, false) && sp.getBoolean(KEY_AUTO_LOCK_ENABLED, true)
    }

    /**
     * Di trú một lần cấu hình PIN/Biometric cũ từ Kotlin DataStore/AndroidKeyStore sang Rust SQLite `settings_repo`.
     */
    suspend fun migratePinSecurityToRustIfNeeded(
        context: Context,
        engine: SoulLinkEngine,
    ): PinSecurityStateRecord = withContext(Dispatchers.IO) {
        val current = engine.getPinSecurityState()
        if (current.migratedFromLegacy) {
            return@withContext current
        }

        val ds = pinDataStore(context)
        val snapshotResult = runCatching { ds.data.first() }
        if (snapshotResult.isFailure) {
            return@withContext current
        }
        val snapshot = snapshotResult.getOrNull()
        val sp = prefs(context)

        val hasLegacyPin = snapshot?.get(DS_KEY_HAS_PIN) ?: sp.getBoolean(KEY_HAS_CUSTOM_PIN, false)
        val legacyHex = unsealLegacyHash(snapshot?.get(DS_KEY_SEALED_PIN_SHA256))
            ?: sp.getString(KEY_PIN_SHA256, null)?.takeIf { it.length == 64 }

        // Nếu có cờ PIN cũ nhưng chưa giải mã/đọc được hash (lỗi Keystore tạm thời), giữ nguyên dữ liệu legacy
        if (hasLegacyPin && legacyHex.isNullOrBlank()) {
            return@withContext current
        }

        val pinEnabled = hasLegacyPin && !legacyHex.isNullOrBlank()
        val biometricEnabled = pinEnabled && (
            snapshot?.get(DS_KEY_BIOMETRIC_UNLOCK)
                ?: sp.getBoolean(KEY_BIOMETRIC_UNLOCK_ENABLED, false)
            )
        val autoLockEnabled = if (pinEnabled) {
            snapshot?.get(DS_KEY_AUTO_LOCK)
                ?: sp.getBoolean(KEY_AUTO_LOCK_ENABLED, true)
        } else {
            true
        }
        val timeoutRaw = snapshot?.get(DS_KEY_AUTO_LOCK_TIMEOUT)
            ?: sp.getString(KEY_AUTO_LOCK_TIMEOUT, "immediate")
        val timeoutSecs = when (timeoutRaw?.lowercase()) {
            "1m" -> 60L
            "5m" -> 300L
            else -> 0L
        }
        val wasLockedOnExit = pinEnabled && sp.getBoolean(KEY_WAS_LOCKED_ON_EXIT, false)

        val migrateResult = runCatching {
            engine.migrateLegacyPinSettings(
                legacyPinSha256Hex = legacyHex,
                pinEnabled = pinEnabled,
                biometricEnabled = biometricEnabled,
                autoLockEnabled = autoLockEnabled,
                timeoutSecs = timeoutSecs,
                lastUnlockedBackgroundMs = 0L,
            )
        }
        var migrated = migrateResult.getOrNull() ?: return@withContext current
        if (wasLockedOnExit) {
            migrated = runCatching { engine.markAppLocked() }.getOrDefault(migrated)
        }

        if (migrateResult.isSuccess) {
            runCatching {
                ds.edit { mutable ->
                    mutable.remove(DS_KEY_SEALED_PIN_SHA256)
                    mutable.remove(DS_KEY_HAS_PIN)
                    mutable.remove(DS_KEY_AUTO_LOCK)
                    mutable.remove(DS_KEY_AUTO_LOCK_TIMEOUT)
                    mutable.remove(DS_KEY_BIOMETRIC_UNLOCK)
                }
            }
            sp.edit()
                .remove(KEY_PIN_SHA256)
                .remove(KEY_HAS_CUSTOM_PIN)
                .remove(KEY_AUTO_LOCK_ENABLED)
                .remove(KEY_AUTO_LOCK_TIMEOUT)
                .remove(KEY_BIOMETRIC_UNLOCK_ENABLED)
                .remove(KEY_LAST_UNLOCKED_BG_ELAPSED_MS)
                .remove(KEY_WAS_LOCKED_ON_EXIT)
                .apply()
        }

        migrated
    }

    /**
     * Xóa sạch mã băm PIN legacy trong DataStore & SharedPreferences khi đặt lại/xóa mã PIN.
     */
    suspend fun clearLegacyPinStorage(context: Context) = withContext(Dispatchers.IO) {
        val ds = pinDataStore(context)
        runCatching {
            ds.edit { mutable ->
                mutable.remove(DS_KEY_SEALED_PIN_SHA256)
                mutable.remove(DS_KEY_HAS_PIN)
                mutable.remove(DS_KEY_AUTO_LOCK)
                mutable.remove(DS_KEY_AUTO_LOCK_TIMEOUT)
                mutable.remove(DS_KEY_BIOMETRIC_UNLOCK)
            }
        }
        prefs(context).edit()
            .remove(KEY_PIN_SHA256)
            .remove(KEY_HAS_CUSTOM_PIN)
            .remove(KEY_AUTO_LOCK_ENABLED)
            .remove(KEY_AUTO_LOCK_TIMEOUT)
            .remove(KEY_BIOMETRIC_UNLOCK_ENABLED)
            .remove(KEY_LAST_UNLOCKED_BG_ELAPSED_MS)
            .remove(KEY_WAS_LOCKED_ON_EXIT)
            .apply()
    }

    /**
     * Đọc số điện thoại / email legacy còn sót trong SharedPreferences (chưa từng di trú).
     */
    fun peekLegacySharedPrefsContactMetadata(
        context: Context,
        userKey: String,
    ): Pair<String, String> {
        val normalizedKey = userKey.ifBlank { "default" }
        val sp = prefs(context)
        val phone = sp.getString("user_phone_$normalizedKey", null)?.trim().orEmpty()
        val email = sp.getString("user_email_$normalizedKey", null)?.trim().orEmpty()
        return phone to email
    }

    /**
     * Di trú một lần số điện thoại & email cũ từ SharedPreferences sang Rust SQLite `app_settings`.
     */
    fun migrateUserContactMetadataToRustIfNeeded(
        context: Context,
        engine: SoulLinkEngine,
        userKey: String,
    ): UserContactMetadataRecord {
        val normalizedKey = userKey.ifBlank { "default" }
        val currentResult = runCatching { engine.getUserContactMetadata(normalizedKey) }
        val sp = prefs(context)
        val phonePrefKey = "user_phone_$normalizedKey"
        val emailPrefKey = "user_email_$normalizedKey"
        val legacyPhone = sp.getString(phonePrefKey, null)?.trim().orEmpty()
        val legacyEmail = sp.getString(emailPrefKey, null)?.trim().orEmpty()
        val current = currentResult.getOrNull() ?: return UserContactMetadataRecord(
            phoneNumber = legacyPhone,
            email = legacyEmail,
        )
        if (legacyPhone.isEmpty() && legacyEmail.isEmpty()) {
            return current
        }
        val mergedPhone = current.phoneNumber.ifBlank { legacyPhone }
        val mergedEmail = current.email.ifBlank { legacyEmail }
        val persistResult = runCatching {
            engine.setUserContactMetadata(normalizedKey, mergedPhone, mergedEmail)
        }
        val persisted = persistResult.getOrNull()
        if (persisted != null) {
            sp.edit()
                .remove(phonePrefKey)
                .remove(emailPrefKey)
                .apply()
            return persisted
        }
        return UserContactMetadataRecord(phoneNumber = mergedPhone, email = mergedEmail)
    }

    fun isBatteryOptPromptDismissed(context: Context): Boolean =
        prefs(context).getBoolean(KEY_BATTERY_OPT_PROMPT_DISMISSED, false)

    fun setBatteryOptPromptDismissed(context: Context, dismissed: Boolean) {
        prefs(context).edit().putBoolean(KEY_BATTERY_OPT_PROMPT_DISMISSED, dismissed).apply()
    }

    private fun termsDataStore(context: Context): DataStore<Preferences> {
        termsDataStoreInstance?.let { return it }
        return synchronized(this) {
            termsDataStoreInstance ?: PreferenceDataStoreFactory.create(
                produceFile = {
                    val dir = File(context.applicationContext.filesDir, "datastore")
                    if (!dir.exists()) dir.mkdirs()
                    File(dir, "soullink_terms_acceptance.preferences_pb")
                },
            ).also { termsDataStoreInstance = it }
        }
    }

    suspend fun getAcceptedTermsVersion(context: Context): String? = withContext(Dispatchers.IO) {
        termsDataStore(context).data.first()[DS_KEY_ACCEPTED_TERMS_VERSION]
    }

    suspend fun hasAcceptedCurrentTerms(
        context: Context,
        currentVersion: String = TermsContent.CURRENT_TERMS_VERSION,
    ): Boolean = getAcceptedTermsVersion(context) == currentVersion

    suspend fun setAcceptedTermsVersion(
        context: Context,
        version: String = TermsContent.CURRENT_TERMS_VERSION,
    ) {
        withContext(Dispatchers.IO) {
            termsDataStore(context).edit { prefs ->
                prefs[DS_KEY_ACCEPTED_TERMS_VERSION] = version
            }
        }
    }

    fun getDataQualityPreference(context: Context): DataQualityPreference {
        val raw = prefs(context).getString(KEY_DATA_QUALITY_PREFERENCE, DataQualityPreference.AUTO.id)
        return DataQualityPreference.fromId(raw)
    }

    fun setDataQualityPreference(context: Context, preference: DataQualityPreference) {
        prefs(context).edit().putString(KEY_DATA_QUALITY_PREFERENCE, preference.id).apply()
    }

    fun getPersistedDeviceId(context: Context): String? =
        prefs(context).getString(KEY_PERSISTED_DEVICE_ID, null)?.trim()?.takeIf { it.isNotEmpty() }

    fun setPersistedDeviceId(context: Context, deviceId: String) {
        val clean = deviceId.trim()
        if (clean.isNotEmpty()) {
            prefs(context).edit().putString(KEY_PERSISTED_DEVICE_ID, clean).commit()
        }
    }
}
