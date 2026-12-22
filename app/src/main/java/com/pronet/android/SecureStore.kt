package com.pronet.android

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Encrypts sensitive preference values (server configs, subscription URLs)
 * at rest with an AES-256-GCM key held in the Android Keystore. The key
 * never leaves the Keystore and is not backed up; combined with
 * allowBackup=false the ciphertext is useless off-device.
 *
 * Stored form: `enc:v1:` + Base64(12-byte IV || ciphertext+tag).
 *
 * Fallback: if the Keystore is unavailable (broken OEM keystore, etc.)
 * [encrypt] returns the plaintext unchanged and records [lastError], so the
 * app keeps working instead of losing the user's configs. Callers can check
 * [isEncrypted] / [lastError] to surface that degraded state honestly.
 */
object SecureStore {
    const val PREFIX = "enc:v1:"
    private const val ALIAS = "pronet_store_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val IV_BYTES = 12
    private const val TAG_BITS = 128

    /** Last Keystore/crypto failure, for diagnostics/UI. Null when healthy. */
    @Volatile var lastError: String? = null
        private set

    private val lock = Any()

    fun isEncrypted(stored: String?): Boolean = stored?.startsWith(PREFIX) == true

    /** True when a Keystore key can be obtained/created right now. */
    fun isAvailable(): Boolean = synchronized(lock) { getOrCreateKey() != null }

    /**
     * Returns `enc:v1:...` ciphertext, or [plain] unchanged if encryption
     * is unavailable (see class doc). Never throws.
     */
    fun encrypt(plain: String): String = synchronized(lock) {
        try {
            val key = getOrCreateKey() ?: return@synchronized plain
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(Cipher.ENCRYPT_MODE, key) // Keystore generates a fresh IV
            val iv = cipher.iv ?: throw IllegalStateException("No IV from cipher")
            val body = cipher.doFinal(plain.toByteArray(Charsets.UTF_8))
            lastError = null
            PREFIX + Base64.encodeToString(iv + body, Base64.NO_WRAP)
        } catch (e: Exception) {
            lastError = e.message ?: e.javaClass.simpleName
            plain
        }
    }

    /**
     * Decrypts an `enc:v1:` value. Plaintext input is returned as-is (legacy
     * values before migration). Returns null only when an encrypted value
     * cannot be decrypted (key lost/corrupt data); never throws.
     */
    fun decrypt(stored: String): String? = synchronized(lock) {
        if (!isEncrypted(stored)) return@synchronized stored
        try {
            val key = getOrCreateKey() ?: return@synchronized null
            val raw = Base64.decode(stored.removePrefix(PREFIX), Base64.NO_WRAP)
            if (raw.size <= IV_BYTES) throw IllegalStateException("Ciphertext too short")
            val cipher = Cipher.getInstance(TRANSFORMATION)
            cipher.init(
                Cipher.DECRYPT_MODE, key,
                GCMParameterSpec(TAG_BITS, raw.copyOfRange(0, IV_BYTES)),
            )
            val plain = cipher.doFinal(raw.copyOfRange(IV_BYTES, raw.size))
            lastError = null
            String(plain, Charsets.UTF_8)
        } catch (e: Exception) {
            lastError = e.message ?: e.javaClass.simpleName
            null
        }
    }

    /**
     * Deletes the Keystore key, making existing ciphertext unrecoverable.
     * Deliberately NOT called by Store.clearAll: clearing prefs while keeping
     * the key lets the user re-add configs without a key-regeneration race.
     */
    fun deleteKey() = synchronized(lock) {
        runCatching {
            KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
                .deleteEntry(ALIAS)
        }
        Unit
    }

    private fun getOrCreateKey(): SecretKey? {
        return try {
            val ks = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            (ks.getEntry(ALIAS, null) as? KeyStore.SecretKeyEntry)?.secretKey?.let { return it }
            val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
            generator.init(
                KeyGenParameterSpec.Builder(
                    ALIAS,
                    KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
                )
                    .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                    .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                    .setKeySize(256)
                    .setRandomizedEncryptionRequired(true)
                    .build()
            )
            generator.generateKey()
        } catch (e: Exception) {
            lastError = e.message ?: e.javaClass.simpleName
            null
        }
    }
}
