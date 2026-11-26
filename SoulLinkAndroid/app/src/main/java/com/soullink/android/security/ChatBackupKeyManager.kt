package com.soullink.android.security

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Manages the user's E2EE Chat Backup Key using PBKDF2WithHmacSHA256 + AES-256-GCM
 * and persists the derived local decryption key wrapped by AndroidKeyStore AES-256-GCM
 * inside private SharedPreferences.
 */
object ChatBackupKeyManager {
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val WRAPPER_KEY_ALIAS = "soullink_chat_backup_wrapper_v1"
    private const val PREFS_NAME = "soullink_chat_backup_secure_prefs"
    private const val KEY_PREFIX_DEK = "dek_wrapped_"
    private const val KEY_PREFIX_SALT = "salt_"
    private const val PBKDF2_ITERATIONS = 120_000
    private const val KEY_LENGTH_BITS = 256
    private const val GCM_TAG_BITS = 128
    private const val GCM_IV_BYTES = 12

    data class DerivedKeyBundle(
        val saltB64: String,
        val verifierB64: String,
    )

    private fun prefs(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    private fun normalizeUserKey(userId: String): String =
        userId.trim().lowercase().ifBlank { "default" }

    private fun getOrCreateWrapperKey(): SecretKey {
        val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = ks.getKey(WRAPPER_KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val keyGen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            WRAPPER_KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGen.init(spec)
        return keyGen.generateKey()
    }

    private fun wrapWithKeystore(plainBytes: ByteArray): String {
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateWrapperKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plainBytes)
        val combined = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun unwrapWithKeystore(wrappedB64: String): ByteArray? = runCatching {
        val combined = Base64.decode(wrappedB64, Base64.NO_WRAP)
        if (combined.size <= GCM_IV_BYTES) return null
        val iv = combined.copyOfRange(0, GCM_IV_BYTES)
        val ciphertext = combined.copyOfRange(GCM_IV_BYTES, combined.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateWrapperKey(), GCMParameterSpec(GCM_TAG_BITS, iv))
        cipher.doFinal(ciphertext)
    }.getOrNull()

    private fun deriveKeyBytes(passphrase: String, saltBytes: ByteArray): ByteArray {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(passphrase.toCharArray(), saltBytes, PBKDF2_ITERATIONS, KEY_LENGTH_BITS)
        return try {
            factory.generateSecret(spec).encoded
        } finally {
            spec.clearPassword()
        }
    }

    private fun computeVerifierB64(keyBytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(keyBytes)
        return Base64.encodeToString(digest, Base64.NO_WRAP)
    }

    fun deriveAndSaveKey(
        context: Context,
        userId: String,
        passphrase: String,
    ): DerivedKeyBundle {
        val salt = ByteArray(16)
        SecureRandom().nextBytes(salt)
        val keyBytes = deriveKeyBytes(passphrase, salt)
        val saltB64 = Base64.encodeToString(salt, Base64.NO_WRAP)
        val verifierB64 = computeVerifierB64(keyBytes)

        val userKey = normalizeUserKey(userId)
        val wrapped = wrapWithKeystore(keyBytes)
        prefs(context).edit()
            .putString(KEY_PREFIX_DEK + userKey, wrapped)
            .putString(KEY_PREFIX_SALT + userKey, saltB64)
            .apply()

        return DerivedKeyBundle(saltB64 = saltB64, verifierB64 = verifierB64)
    }

    fun unlockWithPassphrase(
        context: Context,
        userId: String,
        passphrase: String,
        saltB64: String? = null,
    ): DerivedKeyBundle? = runCatching {
        val userKey = normalizeUserKey(userId)
        val effectiveSaltB64 = saltB64?.takeIf { it.isNotBlank() }
            ?: prefs(context).getString(KEY_PREFIX_SALT + userKey, null)
            ?: return@runCatching null
        val salt = Base64.decode(effectiveSaltB64, Base64.NO_WRAP)
        val keyBytes = deriveKeyBytes(passphrase, salt)
        val verifierB64 = computeVerifierB64(keyBytes)
        val wrapped = wrapWithKeystore(keyBytes)
        prefs(context).edit()
            .putString(KEY_PREFIX_DEK + userKey, wrapped)
            .putString(KEY_PREFIX_SALT + userKey, effectiveSaltB64)
            .apply()
        DerivedKeyBundle(saltB64 = effectiveSaltB64, verifierB64 = verifierB64)
    }.getOrNull()

    fun hasLocalKey(context: Context, userId: String): Boolean {
        val userKey = normalizeUserKey(userId)
        val wrapped = prefs(context).getString(KEY_PREFIX_DEK + userKey, null) ?: return false
        return unwrapWithKeystore(wrapped) != null
    }

    fun clearLocalKey(context: Context, userId: String) {
        val userKey = normalizeUserKey(userId)
        prefs(context).edit()
            .remove(KEY_PREFIX_DEK + userKey)
            .remove(KEY_PREFIX_SALT + userKey)
            .apply()
    }

    private fun getLocalSecretKey(context: Context, userId: String): SecretKey? {
        val userKey = normalizeUserKey(userId)
        val wrapped = prefs(context).getString(KEY_PREFIX_DEK + userKey, null) ?: return null
        val keyBytes = unwrapWithKeystore(wrapped) ?: return null
        return SecretKeySpec(keyBytes, "AES")
    }

    fun encryptPayload(context: Context, userId: String, plaintext: String): String? = runCatching {
        val key = getLocalSecretKey(context, userId) ?: return@runCatching null
        val iv = ByteArray(GCM_IV_BYTES)
        SecureRandom().nextBytes(iv)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(iv.size + ciphertext.size)
        System.arraycopy(iv, 0, combined, 0, iv.size)
        System.arraycopy(ciphertext, 0, combined, iv.size, ciphertext.size)
        Base64.encodeToString(combined, Base64.NO_WRAP)
    }.getOrNull()

    fun decryptPayload(context: Context, userId: String, encryptedB64: String): String? = runCatching {
        val key = getLocalSecretKey(context, userId) ?: return@runCatching null
        val combined = Base64.decode(encryptedB64, Base64.NO_WRAP)
        if (combined.size <= GCM_IV_BYTES) return@runCatching null
        val iv = combined.copyOfRange(0, GCM_IV_BYTES)
        val ciphertext = combined.copyOfRange(GCM_IV_BYTES, combined.size)
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val plainBytes = cipher.doFinal(ciphertext)
        String(plainBytes, Charsets.UTF_8)
    }.getOrNull()
}
