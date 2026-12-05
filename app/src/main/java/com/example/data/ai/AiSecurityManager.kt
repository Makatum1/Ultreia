package com.example.data.ai

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import com.example.BuildConfig
import java.security.KeyStore
import java.security.MessageDigest
import java.time.LocalDate
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec

enum class AiPasscodeTier {
    LIMITED,
    UNLIMITED,
    INVALID
}

enum class StoredAiTier {
    NONE,
    LIMITED,
    UNLIMITED
}

object AiSecurityManager {

    private const val PREFS_KEY_SECURE = "ultreia_secure_ai_key"
    private const val FIELD_ENC_API_KEY = "enc_groq_api_key"
    private const val FIELD_ENC_GEOAPIFY_KEY = "enc_geoapify_api_key"
    private const val KEYSTORE_PROVIDER = "AndroidKeyStore"
    private const val KEYSTORE_ALIAS = "ultreia_groq_api_key_aes"

    private const val PREFS_QUOTA = "ultreia_ai_prefs"
    private const val KEY_MAX_SEEN_EPOCH_DAY = "ai_max_seen_epoch_day"
    private const val KEY_LIMITED_USES_TODAY = "ai_limited_uses_today"
    private const val KEY_STORED_TIER = "ai_stored_tier"
    const val DAILY_LIMITED_USES = 3

    private const val PBKDF2_ITERATIONS = 120_000
    private const val PBKDF2_KEY_BITS = 256

    fun verifyPasscode(input: String): AiPasscodeTier {
        val candidate = input.trim()
        if (candidate.isEmpty()) return AiPasscodeTier.INVALID

        if (matchesPbkdf2(candidate, BuildConfig.AI_UNLIMITED_SALT, BuildConfig.AI_UNLIMITED_HASH)) {
            return AiPasscodeTier.UNLIMITED
        }
        if (matchesPbkdf2(candidate, BuildConfig.AI_LIMITED_SALT, BuildConfig.AI_LIMITED_HASH)) {
            return AiPasscodeTier.LIMITED
        }
        return AiPasscodeTier.INVALID
    }

    private fun matchesPbkdf2(candidate: String, saltB64: String, expectedHashB64: String): Boolean {
        if (saltB64.isBlank() || expectedHashB64.isBlank()) return false
        return try {
            val salt = Base64.decode(saltB64, Base64.NO_WRAP)
            val expectedHash = Base64.decode(expectedHashB64, Base64.NO_WRAP)
            val spec = PBEKeySpec(candidate.toCharArray(), salt, PBKDF2_ITERATIONS, PBKDF2_KEY_BITS)
            val derived = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded
            MessageDigest.isEqual(derived, expectedHash)
        } catch (_: Exception) {
            false
        }
    }

    private fun getOrCreateAesKey(): SecretKey {
        val keyStore = KeyStore.getInstance(KEYSTORE_PROVIDER).apply { load(null) }
        val existing = keyStore.getKey(KEYSTORE_ALIAS, null) as? SecretKey
        if (existing != null) return existing

        val keyGenerator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, KEYSTORE_PROVIDER)
        val spec = KeyGenParameterSpec.Builder(
            KEYSTORE_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    fun saveGroqApiKey(context: Context, rawApiKey: String): Boolean {
        val clean = rawApiKey.trim()
        if (clean.isBlank()) {
            clearGroqApiKey(context)
            return true
        }
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateAesKey())
            val iv = cipher.iv
            val encrypted = cipher.doFinal(clean.toByteArray(Charsets.UTF_8))
            val stored = Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
                Base64.encodeToString(encrypted, Base64.NO_WRAP)
            context.getSharedPreferences(PREFS_KEY_SECURE, Context.MODE_PRIVATE)
                .edit()
                .putString(FIELD_ENC_API_KEY, stored)
                .apply()
            true
        } catch (_: Exception) {
            false
        }
    }

    fun getGroqApiKey(context: Context): String? {
        val stored = context.getSharedPreferences(PREFS_KEY_SECURE, Context.MODE_PRIVATE)
            .getString(FIELD_ENC_API_KEY, null)
            ?.takeIf { it.contains(":") }
            ?: return null
        return try {
            val parts = stored.split(":", limit = 2)
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val cipherBytes = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateAesKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(cipherBytes), Charsets.UTF_8).trim().takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    fun hasGroqApiKey(context: Context): Boolean = !getGroqApiKey(context).isNullOrBlank()

    fun clearGroqApiKey(context: Context) {
        context.getSharedPreferences(PREFS_KEY_SECURE, Context.MODE_PRIVATE)
            .edit()
            .remove(FIELD_ENC_API_KEY)
            .apply()
    }

    fun saveGeoapifyApiKey(context: Context, rawApiKey: String): Boolean {
        val clean = rawApiKey.trim()
        if (clean.isBlank()) {
            context.getSharedPreferences(PREFS_KEY_SECURE, Context.MODE_PRIVATE)
                .edit()
                .remove(FIELD_ENC_GEOAPIFY_KEY)
                .apply()
            return true
        }
        return try {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, getOrCreateAesKey())
            val iv = cipher.iv
            val encrypted = cipher.doFinal(clean.toByteArray(Charsets.UTF_8))
            val stored = Base64.encodeToString(iv, Base64.NO_WRAP) + ":" +
                Base64.encodeToString(encrypted, Base64.NO_WRAP)
            context.getSharedPreferences(PREFS_KEY_SECURE, Context.MODE_PRIVATE)
                .edit()
                .putString(FIELD_ENC_GEOAPIFY_KEY, stored)
                .apply()
            true
        } catch (_: Exception) {
            false
        }
    }

    fun getGeoapifyApiKey(context: Context): String? {
        val stored = context.getSharedPreferences(PREFS_KEY_SECURE, Context.MODE_PRIVATE)
            .getString(FIELD_ENC_GEOAPIFY_KEY, null)
            ?.takeIf { it.contains(":") }
            ?: return null
        return try {
            val parts = stored.split(":", limit = 2)
            val iv = Base64.decode(parts[0], Base64.NO_WRAP)
            val cipherBytes = Base64.decode(parts[1], Base64.NO_WRAP)
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(Cipher.DECRYPT_MODE, getOrCreateAesKey(), GCMParameterSpec(128, iv))
            String(cipher.doFinal(cipherBytes), Charsets.UTF_8).trim().takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    fun hasGeoapifyApiKey(context: Context): Boolean = !getGeoapifyApiKey(context).isNullOrBlank()

    private fun syncAndReadLimitedUses(context: Context): Int {
        val prefs = context.getSharedPreferences(PREFS_QUOTA, Context.MODE_PRIVATE)
        val todayEpoch = LocalDate.now().toEpochDay()
        val maxSeenEpoch = prefs.getLong(KEY_MAX_SEEN_EPOCH_DAY, Long.MIN_VALUE)

        if (maxSeenEpoch == Long.MIN_VALUE) {
            prefs.edit()
                .putLong(KEY_MAX_SEEN_EPOCH_DAY, todayEpoch)
                .putInt(KEY_LIMITED_USES_TODAY, 0)
                .apply()
            return 0
        }

        if (todayEpoch > maxSeenEpoch) {
            prefs.edit()
                .putLong(KEY_MAX_SEEN_EPOCH_DAY, todayEpoch)
                .putInt(KEY_LIMITED_USES_TODAY, 0)
                .apply()
            return 0
        }

        return prefs.getInt(KEY_LIMITED_USES_TODAY, 0).coerceAtLeast(0)
    }

    fun getRemainingLimitedUses(context: Context): Int {
        val used = syncAndReadLimitedUses(context)
        return (DAILY_LIMITED_USES - used).coerceIn(0, DAILY_LIMITED_USES)
    }

    fun consumeLimitedUse(context: Context): Int {
        val used = syncAndReadLimitedUses(context)
        val newUsed = used + 1
        context.getSharedPreferences(PREFS_QUOTA, Context.MODE_PRIVATE)
            .edit()
            .putInt(KEY_LIMITED_USES_TODAY, newUsed)
            .apply()
        return (DAILY_LIMITED_USES - newUsed).coerceIn(0, DAILY_LIMITED_USES)
    }

    fun getStoredTier(context: Context): StoredAiTier {
        val raw = context.getSharedPreferences(PREFS_QUOTA, Context.MODE_PRIVATE)
            .getString(KEY_STORED_TIER, StoredAiTier.NONE.name)
        return try {
            StoredAiTier.valueOf(raw ?: StoredAiTier.NONE.name)
        } catch (_: Exception) {
            StoredAiTier.NONE
        }
    }

    fun saveStoredTier(context: Context, tier: StoredAiTier) {
        context.getSharedPreferences(PREFS_QUOTA, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_STORED_TIER, tier.name)
            .apply()
    }
}
