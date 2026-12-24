package com.nabin.stardive.shared

import android.content.Context
import android.content.SharedPreferences
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class StardiveSettings(
    val modelMode: String = MODE_AUTOMATIC,
    val customModel: String = "",
    /** Original VoiceChoice: automatic / soniox / apple / openRouter.
     *  Android port: automatic / soniox / android (SpeechRecognizer,
     *  the Apple Speech equivalent). OpenRouter voice models are not
     *  ported, so they are not offered. */
    val voiceChoice: String = VOICE_AUTOMATIC,
    val voiceLanguage: String = "en-US",
    val maxSteps: Int = 20,
    val countdownSeconds: Int = 3,
    val skipCountdown: Boolean = false,
    val ttsEnabled: Boolean = true,
    val includeScreenshot: Boolean = true
) {
    /** Ordered model IDs to try. Automatic mirrors the original iOS app. */
    fun modelChain(): List<String> = when (modelMode) {
        MODE_AUTOMATIC -> AUTOMATIC_MODELS
        MODE_CUSTOM -> listOf(customModel.trim()).filter { it.isNotBlank() }
        else -> listOf(modelMode)
    }

    companion object {
        const val MODE_AUTOMATIC = "automatic"
        const val MODE_CUSTOM = "custom"
        const val VOICE_AUTOMATIC = "automatic"
        const val VOICE_SONIOX = "soniox"
        const val VOICE_ANDROID = "android"
        // Exact presets from the original's Presets.swift: Automatic tries
        // DeepSeek V4.1 Flash (Dec 14 build), then GPT-6.1 Terra.
        val AUTOMATIC_MODELS = listOf(
            "deepseek/deepseek-v4.1-flash-1214",
            "openai/gpt-6.1-terra"
        )
        val PRESET_MODELS = listOf(
            "deepseek/deepseek-v4.1-flash-1214",
            "openai/gpt-6.1-terra",
            "google/gemini-3.5-flash",
            "anthropic/claude-opus-5.5"
        )
        fun presetName(id: String): String = when (id) {
            "deepseek/deepseek-v4.1-flash-1214" -> "DeepSeek V4.1 Flash"
            "openai/gpt-6.1-terra" -> "GPT-6.1 Terra"
            "google/gemini-3.5-flash" -> "Gemini 3.5 Flash"
            "anthropic/claude-opus-5.5" -> "Claude Opus 5.5"
            else -> id
        }
        val VOICE_LANGUAGES = listOf("en-US", "en-IN", "ne-NP", "hi-IN")
    }
}

/**
 * Settings in SharedPreferences; provider keys (OpenRouter, Soniox) are
 * AES-GCM encrypted with keys held in the Android Keystore (the Keychain
 * equivalent). Plaintext keys never touch disk, logs, or source code.
 */
class SettingsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("stardive_settings", Context.MODE_PRIVATE)

    /** Prominent-disclosure consent (Play Accessibility policy): the
     *  disclosure must be shown and explicitly accepted before the user
     *  is sent to Accessibility settings. Versioned so a material
     *  change to the disclosure re-prompts. */
    fun accessibilityDisclosureAccepted(): Boolean =
        prefs.getInt("accessibility_disclosure_version", 0) >= DisclosureGate.CURRENT_VERSION

    fun setAccessibilityDisclosureAccepted() {
        prefs.edit()
            .putInt("accessibility_disclosure_version", DisclosureGate.CURRENT_VERSION)
            .apply()
    }

    fun load(): StardiveSettings = StardiveSettings(
        modelMode = prefs.getString("model_mode", StardiveSettings.MODE_AUTOMATIC)!!,
        customModel = prefs.getString("custom_model", "")!!,
        voiceChoice = prefs.getString("voice_choice", StardiveSettings.VOICE_AUTOMATIC)!!,
        voiceLanguage = prefs.getString("voice_language", "en-US")!!,
        maxSteps = prefs.getInt("max_steps", 20),
        countdownSeconds = prefs.getInt("countdown_seconds", 3),
        skipCountdown = prefs.getBoolean("skip_countdown", false),
        ttsEnabled = prefs.getBoolean("tts_enabled", true),
        includeScreenshot = prefs.getBoolean("include_screenshot", true)
    )

    fun save(settings: StardiveSettings) {
        prefs.edit()
            .putString("model_mode", settings.modelMode)
            .putString("custom_model", settings.customModel)
            .putString("voice_choice", settings.voiceChoice)
            .putString("voice_language", settings.voiceLanguage)
            .putInt("max_steps", settings.maxSteps)
            .putInt("countdown_seconds", settings.countdownSeconds)
            .putBoolean("skip_countdown", settings.skipCountdown)
            .putBoolean("tts_enabled", settings.ttsEnabled)
            .putBoolean("include_screenshot", settings.includeScreenshot)
            .apply()
    }

    // Provider keys (OpenRouter actions, Soniox voice), each AES-GCM
    // encrypted under its own Android Keystore alias, like the original's
    // per-provider Keychain entries. Plaintext never touches disk or logs.
    fun hasApiKey(): Boolean = hasSecret(OPENROUTER_SECRET)
    fun saveApiKey(plain: String) = saveSecret(OPENROUTER_SECRET, plain)
    fun apiKey(): String? = secret(OPENROUTER_SECRET)
    fun clearApiKey() = saveApiKey("")

    fun hasSonioxKey(): Boolean = hasSecret(SONIOX_SECRET)
    fun saveSonioxKey(plain: String) = saveSecret(SONIOX_SECRET, plain)
    fun sonioxKey(): String? = secret(SONIOX_SECRET)
    fun clearSonioxKey() = saveSonioxKey("")

    private data class SecretSlot(val prefsPrefix: String, val keyAlias: String)

    private fun hasSecret(slot: SecretSlot): Boolean =
        !prefs.getString("${slot.prefsPrefix}_enc", null).isNullOrBlank()

    private fun saveSecret(slot: SecretSlot, plain: String) {
        if (plain.isBlank()) {
            prefs.edit()
                .remove("${slot.prefsPrefix}_enc")
                .remove("${slot.prefsPrefix}_iv")
                .apply()
            return
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, keystoreKey(slot.keyAlias))
        val encrypted = cipher.doFinal(plain.trim().toByteArray(Charsets.UTF_8))
        prefs.edit()
            .putString(
                "${slot.prefsPrefix}_enc",
                Base64.encodeToString(encrypted, Base64.NO_WRAP)
            )
            .putString(
                "${slot.prefsPrefix}_iv",
                Base64.encodeToString(cipher.iv, Base64.NO_WRAP)
            )
            .apply()
    }

    private fun secret(slot: SecretSlot): String? {
        val enc = prefs.getString("${slot.prefsPrefix}_enc", null) ?: return null
        val iv = prefs.getString("${slot.prefsPrefix}_iv", null) ?: return null
        return runCatching {
            val cipher = Cipher.getInstance("AES/GCM/NoPadding")
            cipher.init(
                Cipher.DECRYPT_MODE,
                keystoreKey(slot.keyAlias),
                GCMParameterSpec(128, Base64.decode(iv, Base64.NO_WRAP))
            )
            String(cipher.doFinal(Base64.decode(enc, Base64.NO_WRAP)), Charsets.UTF_8)
        }.getOrNull()
    }

    private fun keystoreKey(alias: String): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getEntry(alias, null) as? KeyStore.SecretKeyEntry)?.let {
            return it.secretKey
        }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(
            KeyGenParameterSpec.Builder(
                alias,
                KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
            )
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build()
        )
        return generator.generateKey()
    }

    private companion object {
        // Existing installs keep their OpenRouter key: same prefs names
        // ("api_key_enc"/"api_key_iv") and same Keystore alias as 1.0.0.
        val OPENROUTER_SECRET = SecretSlot("api_key", "stardive_openrouter_key")
        val SONIOX_SECRET = SecretSlot("soniox_key", "stardive_soniox_key")
    }
}
