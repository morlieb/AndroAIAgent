package de.androaiagent.app.core.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import org.json.JSONObject
import java.security.KeyStore
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

/**
 * Hardware-backed AndroidKeyStore AES-256-GCM vault for API keys
 * plus PBKDF2-HMAC-SHA256 + AES-256-GCM encrypted backup export/import.
 *
 * Persistence guarantee: the key lives under a stable alias in AndroidKeyStore
 * and survives app upgrades (same signing identity). If the key is ever
 * invalidated (e.g. after a key-rotation event), encryptSecret deletes and
 * regenerates it once instead of crashing — a fresh key can only encrypt new
 * secrets, never decrypt old blobs, so decryptSecret reports "" for those.
 */
object CryptoVault {
    class CryptoVaultException(message: String, cause: Throwable? = null) : Exception(message, cause)

    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEY_ALIAS = "androaiagent_agent_api_key_v1"
    private const val AES_GCM = "AES/GCM/NoPadding"
    private const val GCM_TAG_BITS = 128
    private const val IV_BYTES = 12
    private const val SALT_BYTES = 16
    private const val PBKDF2_ITERATIONS = 100_000

    private fun getOrCreateKeystoreKey(): SecretKey {
        val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = ks.getKey(KEY_ALIAS, null)
        if (existing is SecretKey) return existing
        return createKey()
    }

    private fun createKey(): SecretKey {
        val gen = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        gen.init(spec)
        return gen.generateKey()
    }

    private fun deleteKeystoreKey() {
        runCatching {
            val ks = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
            if (ks.containsAlias(KEY_ALIAS)) ks.deleteEntry(KEY_ALIAS)
        }
    }

    /** True when [blob] can be decrypted with the current keystore key. */
    fun isSecretUsable(blob: String): Boolean = blob.isNotBlank() && decryptSecret(blob).isNotBlank()

    private fun encryptWithKey(plaintext: String, key: SecretKey): String {
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val ct = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))
        return JSONObject()
            .put("v", 1)
            .put("iv", Base64.encodeToString(iv, Base64.NO_WRAP))
            .put("ct", Base64.encodeToString(ct, Base64.NO_WRAP))
            .toString()
    }

    fun encryptSecret(plaintext: String): String {
        if (plaintext.isEmpty()) return ""
        return try {
            encryptWithKey(plaintext, getOrCreateKeystoreKey())
        } catch (first: Exception) {
            // Invalidated key: drop it, regenerate once, retry — never crash the caller.
            deleteKeystoreKey()
            try {
                encryptWithKey(plaintext, createKey())
            } catch (second: Exception) {
                throw CryptoVaultException("Verschlüsselung fehlgeschlagen (AndroidKeyStore): ${second.message}", second)
            }
        }
    }

    fun decryptSecret(blob: String): String {
        if (blob.isBlank()) return ""
        return try {
            val obj = JSONObject(blob)
            val iv = Base64.decode(obj.getString("iv"), Base64.NO_WRAP)
            val ct = Base64.decode(obj.getString("ct"), Base64.NO_WRAP)
            val key = getOrCreateKeystoreKey()
            val cipher = Cipher.getInstance(AES_GCM)
            cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
            String(cipher.doFinal(ct), Charsets.UTF_8)
        } catch (_: Exception) {
            ""
        }
    }

    private fun deriveBackupKey(passphrase: String, salt: ByteArray): SecretKey {
        val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
        val spec = PBEKeySpec(passphrase.toCharArray(), salt, PBKDF2_ITERATIONS, 256)
        val encoded = factory.generateSecret(spec).encoded
        return SecretKeySpec(encoded, "AES")
    }

    fun encryptBackup(plainJson: String, passphrase: String): String {
        require(passphrase.length >= 6) { "Passphrase must be at least 6 characters" }
        val rng = SecureRandom()
        val salt = ByteArray(SALT_BYTES).also { rng.nextBytes(it) }
        val iv = ByteArray(IV_BYTES).also { rng.nextBytes(it) }
        val key = deriveBackupKey(passphrase, salt)
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        val ct = cipher.doFinal(plainJson.toByteArray(Charsets.UTF_8))
        return JSONObject()
            .put("format", "androaiagent-backup-v1")
            .put("kdf", "PBKDF2WithHmacSHA256")
            .put("iter", PBKDF2_ITERATIONS)
            .put("salt", java.util.Base64.getEncoder().encodeToString(salt))
            .put("iv", java.util.Base64.getEncoder().encodeToString(iv))
            .put("ct", java.util.Base64.getEncoder().encodeToString(ct))
            .toString(2)
    }

    fun decryptBackup(encryptedBlob: String, passphrase: String): String {
        val obj = JSONObject(encryptedBlob)
        require(obj.optString("format") == "androaiagent-backup-v1") { "Invalid backup format" }
        val salt = java.util.Base64.getDecoder().decode(obj.getString("salt"))
        val iv = java.util.Base64.getDecoder().decode(obj.getString("iv"))
        val ct = java.util.Base64.getDecoder().decode(obj.getString("ct"))
        val key = deriveBackupKey(passphrase, salt)
        val cipher = Cipher.getInstance(AES_GCM)
        cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(GCM_TAG_BITS, iv))
        return String(cipher.doFinal(ct), Charsets.UTF_8)
    }
}
