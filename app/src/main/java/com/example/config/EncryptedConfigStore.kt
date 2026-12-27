package com.example.config

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import com.example.model.AgentConfig
import com.example.model.AppThemeMode
import com.example.model.PerceptionMode
import com.example.model.ProviderFormat
import com.example.model.UserMemoryProfile
import com.example.model.VoiceLanguageMode
import com.squareup.moshi.Moshi
import com.squareup.moshi.Types
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

class EncryptedConfigStore(context: Context) {

    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val moshi = Moshi.Builder().build()
    private val mapAdapter = moshi.adapter<Map<String, Any?>>(
        Types.newParameterizedType(Map::class.java, String::class.java, Any::class.java)
    )
    private val cryptoLock = Any()
    @Volatile
    private var apiKeyDecryptFailed = false
    @Volatile
    private var memoryDecryptFailed = false

    fun load(): AgentConfig {
        val formatName = prefs.getString(KEY_PROVIDER_FORMAT, ProviderFormat.OPENAI_COMPATIBLE.name)
        val format = ProviderFormat.entries.firstOrNull { it.name == formatName }
            ?: ProviderFormat.OPENAI_COMPATIBLE
        val perceptionName = prefs.getString(KEY_PERCEPTION_MODE, PerceptionMode.UI_TREE.name)
        val perception = PerceptionMode.entries.firstOrNull { it.name == perceptionName }
            ?: PerceptionMode.UI_TREE
        val maxSteps = AgentConfig.normalizeMaxSteps(
            prefs.getInt(KEY_MAX_STEPS_V2, AgentConfig.DEFAULT_MAX_STEPS)
        )
        val rawApiKeyEnc = prefs.getString(KEY_API_KEY_ENC, null)
        val decryptedKeyOrNull = decrypt(rawApiKeyEnc)
        apiKeyDecryptFailed = !rawApiKeyEnc.isNullOrBlank() && decryptedKeyOrNull == null
        val decryptedKey = decryptedKeyOrNull.orEmpty()
        val handsFreeMic = prefs.getBoolean(KEY_HANDS_FREE_MIC_V2, true)
        val storedBaseUrl = prefs.getString(KEY_BASE_URL, "https://api.openai.com/v1").orEmpty()
        val storedModel = prefs.getString(KEY_MODEL_NAME, "gpt-4o").orEmpty()
        val wasVerified = prefs.getBoolean(KEY_VERIFIED, false)
        val storedSig = prefs.getString(KEY_VERIFIED_SIG, "").orEmpty()
        val rawMemoryEnc = prefs.getString(KEY_MEMORY_PROFILE_ENC, null)
        val decryptedMemoryOrNull = decrypt(rawMemoryEnc)
        memoryDecryptFailed = !rawMemoryEnc.isNullOrBlank() && decryptedMemoryOrNull == null
        val memoryProfile = decodeMemoryProfile(decryptedMemoryOrNull)
        val spokenReplies = prefs.getBoolean(KEY_SPOKEN_REPLIES_ENABLED, true)
        val langName = prefs.getString(KEY_VOICE_LANGUAGE_MODE, VoiceLanguageMode.AUTO.name)
        val voiceLang = VoiceLanguageMode.entries.firstOrNull { it.name == langName }
            ?: VoiceLanguageMode.AUTO
        val fastThinking = prefs.getBoolean(KEY_FAST_THINKING_ENABLED, true)
        val themeModeName = prefs.getString(KEY_THEME_MODE, AppThemeMode.SYSTEM.name)
        val themeMode = AppThemeMode.entries.firstOrNull { it.name == themeModeName }
            ?: AppThemeMode.SYSTEM
        val dynamicColorEnabled = prefs.getBoolean(KEY_DYNAMIC_COLOR_ENABLED, true)
        val webSearchEnabled = prefs.getBoolean(KEY_WEB_SEARCH_ENABLED, true)
        val migratedModel = if (storedModel.trim() == LEGACY_NVIDIA_MODEL) {
            CURRENT_NVIDIA_MODEL
        } else {
            storedModel
        }
        val baseConfig = AgentConfig(
            providerFormat = format,
            baseUrl = storedBaseUrl,
            apiKey = decryptedKey,
            modelName = migratedModel,
            perceptionMode = perception,
            maxSteps = maxSteps,
            handsFreeMic = handsFreeMic,
            isVerified = wasVerified,
            lastVerifiedSignature = storedSig,
            memoryProfile = memoryProfile,
            spokenRepliesEnabled = spokenReplies,
            voiceLanguage = voiceLang,
            fastThinkingEnabled = fastThinking,
            themeMode = themeMode,
            dynamicColorEnabled = dynamicColorEnabled,
            webSearchEnabled = webSearchEnabled
        )
        return if (migratedModel != storedModel) {
            val updated = if (wasVerified) {
                baseConfig.copy(lastVerifiedSignature = baseConfig.credentialSignature())
            } else {
                baseConfig
            }
            save(updated)
            updated
        } else {
            baseConfig
        }
    }

    fun save(config: AgentConfig) {
        val rawApiKey = config.apiKey.trim()
        val hasMemory = config.memoryProfile.hasAnyData()
        val rawMemory = if (hasMemory) encodeMemoryProfile(config.memoryProfile) else ""
        val (encryptedKey, encryptedMemory) = encryptBoth(rawApiKey, rawMemory)
        val editor = prefs.edit()
            .putString(KEY_PROVIDER_FORMAT, config.providerFormat.name)
            .putString(KEY_BASE_URL, config.baseUrl.trim())
            .putString(KEY_MODEL_NAME, config.modelName.trim())
            .putString(KEY_PERCEPTION_MODE, config.perceptionMode.name)
            .putInt(
                KEY_MAX_STEPS_V2,
                AgentConfig.normalizeMaxSteps(config.maxSteps)
            )
            .putBoolean(KEY_HANDS_FREE_MIC_V2, config.handsFreeMic)
            .putBoolean(KEY_VERIFIED, config.isVerified)
            .putString(KEY_VERIFIED_SIG, config.lastVerifiedSignature)
            .putBoolean(KEY_SPOKEN_REPLIES_ENABLED, config.spokenRepliesEnabled)
            .putString(KEY_VOICE_LANGUAGE_MODE, config.voiceLanguage.name)
            .putBoolean(KEY_FAST_THINKING_ENABLED, config.fastThinkingEnabled)
            .putString(KEY_THEME_MODE, config.themeMode.name)
            .putBoolean(KEY_DYNAMIC_COLOR_ENABLED, config.dynamicColorEnabled)
            .putBoolean(KEY_WEB_SEARCH_ENABLED, config.webSearchEnabled)
        if (rawApiKey.isEmpty() && apiKeyDecryptFailed) {
            Log.w(TAG, "Skipped clearing API key because the previously stored value failed to decrypt.")
        } else if (encryptedKey != null) {
            editor.putString(KEY_API_KEY_ENC, encryptedKey)
            if (rawApiKey.isNotEmpty()) apiKeyDecryptFailed = false
        } else {
            Log.e(TAG, "Skipped overwriting API key because encryption failed.")
        }
        if (!hasMemory && memoryDecryptFailed) {
            Log.w(TAG, "Skipped clearing memory profile because the previously stored value failed to decrypt.")
        } else if (encryptedMemory != null) {
            editor.putString(KEY_MEMORY_PROFILE_ENC, encryptedMemory)
            if (hasMemory) memoryDecryptFailed = false
        } else {
            Log.e(TAG, "Skipped overwriting memory profile because encryption failed.")
        }
        editor.apply()
    }

    private fun encodeMemoryProfile(profile: UserMemoryProfile): String {
        val facts = profile.rememberedFacts
            .map { it.trim() }
            .filter { it.isNotEmpty() }
            .distinctBy { it.lowercase() }
            .takeLast(UserMemoryProfile.MAX_FACTS)
        val payload = mapOf(
            "customInstructions" to profile.customInstructions.trim(),
            "rememberedFacts" to facts
        )
        return mapAdapter.toJson(payload)
    }

    private fun decodeMemoryProfile(rawJson: String?): UserMemoryProfile {
        if (rawJson.isNullOrBlank()) return UserMemoryProfile()
        return try {
            val map = mapAdapter.fromJson(rawJson) ?: return UserMemoryProfile()
            val facts = (map["rememberedFacts"] as? List<*>)
                ?.mapNotNull { it?.toString()?.trim()?.takeIf { s -> s.isNotEmpty() } }
                ?.distinctBy { it.lowercase() }
                ?.takeLast(UserMemoryProfile.MAX_FACTS)
                .orEmpty()
            UserMemoryProfile(
                customInstructions = map["customInstructions"]?.toString()?.trim().orEmpty(),
                rememberedFacts = facts
            )
        } catch (_: Exception) {
            UserMemoryProfile()
        }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(KEY_ALIAS, null) as? SecretKey
        if (existing != null) return existing
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    private fun encryptBoth(rawApiKey: String, rawMemory: String): Pair<String?, String?> {
        return synchronized(cryptoLock) {
            try {
                val key = getOrCreateKey()
                val encKey = if (rawApiKey.isEmpty()) "" else encryptWithKey(rawApiKey, key)
                val encMem = if (rawMemory.isEmpty()) "" else encryptWithKey(rawMemory, key)
                encKey to encMem
            } catch (first: Exception) {
                Log.w(TAG, "Keystore encryption failed; regenerating key and re-encrypting both fields.", first)
                try {
                    resetKey()
                    val key = getOrCreateKey()
                    val encKey = if (rawApiKey.isEmpty()) "" else encryptWithKey(rawApiKey, key)
                    val encMem = if (rawMemory.isEmpty()) "" else encryptWithKey(rawMemory, key)
                    encKey to encMem
                } catch (second: Exception) {
                    Log.e(TAG, "Keystore encryption failed after key reset.", second)
                    null to null
                }
            }
        }
    }

    private fun encryptWithKey(plainText: String, key: SecretKey): String {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, key)
        val iv = cipher.iv
        val cipherBytes = cipher.doFinal(plainText.toByteArray(Charsets.UTF_8))
        val combined = ByteArray(1 + iv.size + cipherBytes.size)
        combined[0] = iv.size.toByte()
        System.arraycopy(iv, 0, combined, 1, iv.size)
        System.arraycopy(cipherBytes, 0, combined, 1 + iv.size, cipherBytes.size)
        return Base64.encodeToString(combined, Base64.NO_WRAP)
    }

    private fun resetKey() {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        if (keyStore.containsAlias(KEY_ALIAS)) {
            keyStore.deleteEntry(KEY_ALIAS)
        }
    }

    private fun decrypt(encoded: String?): String? {
        if (encoded.isNullOrBlank()) return null
        return synchronized(cryptoLock) {
            try {
                val combined = Base64.decode(encoded, Base64.NO_WRAP)
                if (combined.size < 2) return@synchronized null
                val ivLen = combined[0].toInt() and 0xFF
                if (combined.size <= 1 + ivLen) return@synchronized null
                val iv = combined.copyOfRange(1, 1 + ivLen)
                val cipherBytes = combined.copyOfRange(1 + ivLen, combined.size)
                val cipher = Cipher.getInstance(TRANSFORMATION)
                cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, iv))
                String(cipher.doFinal(cipherBytes), Charsets.UTF_8)
            } catch (e: Exception) {
                Log.w(TAG, "Failed to decrypt stored config value.", e)
                null
            }
        }
    }

    companion object {
        private const val TAG = "EncryptedConfigStore"
        private const val PREFS_NAME = "skypilot_keystore_config"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val KEY_ALIAS = "skypilot_api_key_aes256"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val KEY_PROVIDER_FORMAT = "provider_format"
        private const val KEY_BASE_URL = "base_url"
        private const val KEY_API_KEY_ENC = "api_key_enc"
        private const val KEY_MODEL_NAME = "model_name"
        private const val KEY_PERCEPTION_MODE = "perception_mode"
        private const val KEY_MAX_STEPS_V2 = "max_steps_v2"
        private const val KEY_HANDS_FREE_MIC_V2 = "hands_free_mic_v2"
        private const val KEY_VERIFIED = "verified"
        private const val KEY_VERIFIED_SIG = "verified_sig"
        private const val KEY_MEMORY_PROFILE_ENC = "memory_profile_enc"
        private const val KEY_SPOKEN_REPLIES_ENABLED = "spoken_replies_enabled"
        private const val KEY_VOICE_LANGUAGE_MODE = "voice_language_mode"
        private const val KEY_FAST_THINKING_ENABLED = "fast_thinking_enabled"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_DYNAMIC_COLOR_ENABLED = "dynamic_color_enabled"
        private const val KEY_WEB_SEARCH_ENABLED = "web_search_enabled"
        private const val LEGACY_NVIDIA_MODEL = "nvidia/nemotron-3.5-super-vl-120b-a12b"
        private const val CURRENT_NVIDIA_MODEL = "qwen/qwen4-35b-a3b"
    }
}
