package com.soullink.android.security

import android.app.KeyguardManager
import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyPermanentlyInvalidatedException
import android.security.keystore.KeyProperties
import android.util.Base64
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricManager.Authenticators.BIOMETRIC_STRONG
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import com.soullink.android.security.BiometricAuthHelper.findFragmentActivity
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.PrivateKey
import java.security.SecureRandom
import java.security.Signature
import java.security.spec.ECGenParameterSpec
import org.json.JSONArray
import org.json.JSONObject

data class BiometricAccountEntry(
    val username: String,
    val displayName: String,
    val avatarUrl: String?,
)

enum class StrongBiometricStatus {
    READY,
    NO_SCREEN_LOCK,
    NONE_ENROLLED,
    UNAVAILABLE,
}

/**
 * Hardware-backed ECDSA P-256 (secp256r1) key manager in AndroidKeyStore
 * for 1-tap biometric login, account switching, and password recovery.
 */
object BiometricKeyManager {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS_PREFIX = "soullink_bio_key_"
    private const val PREFS_NAME = "soullink_biometric_accounts_prefs"
    private const val KEY_SAVED_ACCOUNTS = "saved_accounts_json"

    private fun keyAlias(username: String): String =
        KEY_ALIAS_PREFIX + username.trim().lowercase()

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun checkStrongAvailability(context: Context): StrongBiometricStatus {
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        if (keyguard != null && !keyguard.isDeviceSecure) {
            return StrongBiometricStatus.NO_SCREEN_LOCK
        }
        val biometricManager = BiometricManager.from(context)
        return when (biometricManager.canAuthenticate(BIOMETRIC_STRONG)) {
            BiometricManager.BIOMETRIC_SUCCESS -> StrongBiometricStatus.READY
            BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> StrongBiometricStatus.NONE_ENROLLED
            else -> StrongBiometricStatus.UNAVAILABLE
        }
    }

    fun availabilityErrorMessage(status: StrongBiometricStatus): String = when (status) {
        StrongBiometricStatus.READY -> ""
        StrongBiometricStatus.NO_SCREEN_LOCK ->
            "Thiết bị chưa cài đặt khóa màn hình (PIN, Mẫu hình hoặc Mật khẩu). Vui lòng thiết lập trong Cài đặt Android trước."
        StrongBiometricStatus.NONE_ENROLLED ->
            "Thiết bị chưa đăng ký vân tay hoặc khuôn mặt bảo mật cao (Class 3) trong Cài đặt Android."
        StrongBiometricStatus.UNAVAILABLE ->
            "Thiết bị không hỗ trợ phần cứng sinh trắc học chuẩn bảo mật cao cho khóa mật mã."
    }

    fun generateKeyPair(username: String): String {
        val alias = keyAlias(username)
        deleteKeyOnly(username)

        val keyPairGenerator = KeyPairGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_EC,
            ANDROID_KEYSTORE,
        )
        val spec = KeyGenParameterSpec.Builder(alias, KeyProperties.PURPOSE_SIGN)
            .setAlgorithmParameterSpec(ECGenParameterSpec("secp256r1"))
            .setDigests(KeyProperties.DIGEST_SHA256)
            .setUserAuthenticationRequired(true)
            .setInvalidatedByBiometricEnrollment(true)
            .setUserAuthenticationParameters(0, KeyProperties.AUTH_BIOMETRIC_STRONG)
            .build()

        keyPairGenerator.initialize(spec)
        val keyPair = keyPairGenerator.generateKeyPair()
        return Base64.encodeToString(keyPair.public.encoded, Base64.NO_WRAP)
    }

    fun createLocalVerificationChallengeB64(): String {
        val bytes = ByteArray(32)
        SecureRandom().nextBytes(bytes)
        return Base64.encodeToString(bytes, Base64.NO_WRAP)
    }

    fun hasKeyInKeystore(username: String): Boolean = runCatching {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        ks.containsAlias(keyAlias(username))
    }.getOrDefault(false)

    fun deleteKeyOnly(username: String) {
        runCatching {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val alias = keyAlias(username)
            if (ks.containsAlias(alias)) {
                ks.deleteEntry(alias)
            }
        }
    }

    fun deleteKeyAndAccount(context: Context, username: String) {
        deleteKeyOnly(username)
        removeAccount(context, username)
    }

    fun getSavedAccounts(context: Context): List<BiometricAccountEntry> {
        val raw = prefs(context).getString(KEY_SAVED_ACCOUNTS, null).orEmpty()
        if (raw.isBlank()) return emptyList()
        return runCatching {
            val arr = JSONArray(raw)
            buildList {
                for (i in 0 until arr.length()) {
                    val obj = arr.optJSONObject(i) ?: continue
                    val uname = obj.optString("username", "").trim()
                    if (uname.isNotEmpty() && hasKeyInKeystore(uname)) {
                        add(
                            BiometricAccountEntry(
                                username = uname,
                                displayName = obj.optString("display_name", uname).ifBlank { uname },
                                avatarUrl = obj.optString("avatar_url", "").takeIf { it.isNotBlank() },
                            )
                        )
                    }
                }
            }
        }.getOrDefault(emptyList())
    }

    fun isAccountEnabled(context: Context, username: String): Boolean {
        val clean = username.trim().lowercase()
        if (clean.isEmpty()) return false
        return getSavedAccounts(context).any { it.username.equals(clean, ignoreCase = true) }
    }

    fun saveAccount(context: Context, entry: BiometricAccountEntry) {
        val cleanUsername = entry.username.trim().lowercase()
        if (cleanUsername.isEmpty()) return
        val current = getSavedAccounts(context)
            .filterNot { it.username.equals(cleanUsername, ignoreCase = true) }
            .toMutableList()
        current.add(
            0,
            entry.copy(
                username = cleanUsername,
                displayName = entry.displayName.ifBlank { cleanUsername },
            ),
        )
        persistAccounts(context, current)
    }

    fun removeAccount(context: Context, username: String) {
        val clean = username.trim().lowercase()
        if (clean.isEmpty()) return
        val updated = getSavedAccounts(context)
            .filterNot { it.username.equals(clean, ignoreCase = true) }
        persistAccounts(context, updated)
    }

    private fun persistAccounts(context: Context, list: List<BiometricAccountEntry>) {
        val arr = JSONArray()
        list.forEach { item ->
            arr.put(
                JSONObject().apply {
                    put("username", item.username)
                    put("display_name", item.displayName)
                    put("avatar_url", item.avatarUrl.orEmpty())
                }
            )
        }
        prefs(context).edit().putString(KEY_SAVED_ACCOUNTS, arr.toString()).apply()
    }

    fun authenticateAndSign(
        context: Context,
        username: String,
        challengeB64: String,
        title: String = "Xác thực sinh trắc học",
        subtitle: String = "Chạm vân tay hoặc quét khuôn mặt để tiếp tục",
        onSuccess: (signatureB64: String) -> Unit,
        onCancelled: () -> Unit,
        onError: (String) -> Unit,
    ) {
        val activity = context.findFragmentActivity()
        if (activity == null || activity.isFinishing || activity.isDestroyed) {
            onError("Không thể mở hộp thoại sinh trắc học lúc này.")
            return
        }

        val availability = checkStrongAvailability(activity)
        if (availability != StrongBiometricStatus.READY) {
            onError(availabilityErrorMessage(availability))
            return
        }

        val initializedSignature = try {
            val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
            val privateKey = ks.getKey(keyAlias(username), null) as? PrivateKey
            if (privateKey == null) {
                removeAccount(activity, username)
                onError("Không tìm thấy khóa sinh trắc học trên thiết bị. Vui lòng đăng nhập bằng mật khẩu.")
                return
            }
            Signature.getInstance("SHA256withECDSA").apply {
                initSign(privateKey)
            }
        } catch (_: KeyPermanentlyInvalidatedException) {
            deleteKeyAndAccount(activity, username)
            onError("Khóa sinh trắc học đã bị vô hiệu hóa do thay đổi vân tay/khuôn mặt trên máy. Vui lòng đăng nhập mật khẩu và bật lại.")
            return
        } catch (err: Exception) {
            onError(err.message ?: "Không thể khởi tạo chữ ký sinh trắc học.")
            return
        }

        val challengeBytes = runCatching {
            Base64.decode(challengeB64.trim(), Base64.NO_WRAP)
        }.getOrElse {
            onError("Dữ liệu thử thách không hợp lệ.")
            return
        }

        val executor = ContextCompat.getMainExecutor(activity)
        val callback = object : BiometricPrompt.AuthenticationCallback() {
            override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                super.onAuthenticationSucceeded(result)
                try {
                    val sig = result.cryptoObject?.signature
                        ?: throw IllegalStateException("Thiếu CryptoObject sau khi xác thực")
                    sig.update(challengeBytes)
                    val signedBytes = sig.sign()
                    onSuccess(Base64.encodeToString(signedBytes, Base64.NO_WRAP))
                } catch (err: Exception) {
                    onError(err.message ?: "Ký dữ liệu sinh trắc học thất bại.")
                }
            }

            override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
                super.onAuthenticationError(errorCode, errString)
                when (errorCode) {
                    BiometricPrompt.ERROR_NEGATIVE_BUTTON,
                    BiometricPrompt.ERROR_USER_CANCELED,
                    BiometricPrompt.ERROR_CANCELED -> onCancelled()
                    BiometricPrompt.ERROR_LOCKOUT,
                    BiometricPrompt.ERROR_LOCKOUT_PERMANENT ->
                        onError("Sinh trắc học tạm khóa do thử sai nhiều lần. Vui lòng dùng mật khẩu.")
                    else ->
                        onError(errString.toString().ifBlank { "Xác thực sinh trắc học thất bại." })
                }
            }
        }

        val promptInfo = BiometricPrompt.PromptInfo.Builder()
            .setTitle(title)
            .setSubtitle(subtitle)
            .setAllowedAuthenticators(BIOMETRIC_STRONG)
            .setConfirmationRequired(false)
            .setNegativeButtonText("Hủy")
            .build()

        runCatching {
            BiometricPrompt(activity, executor, callback)
                .authenticate(promptInfo, BiometricPrompt.CryptoObject(initializedSignature))
        }.onFailure { err ->
            onError(err.message ?: "Không thể khởi chạy BiometricPrompt.")
        }
    }
}
