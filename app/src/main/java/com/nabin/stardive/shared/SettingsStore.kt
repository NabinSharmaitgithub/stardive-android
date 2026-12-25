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
    val includeScreenshot: Boolean = true,
    // Freefall parity (v1.3.0)
    val provider: String = "openrouter",
    val providerModel: String = "",
    val customBaseUrl: String = "",
    val agentMode: String = AgentMode.DRIVE.id,
    val preferOfflineVoice: Boolean = false,
    val deciderEnabled: Boolean = false,
    val deciderModel: String = "",
    val excludedApps: String = "",
    val appNotes: String = "",
    val brainServerEnabled: Boolean = false,
    val onboardingSeen: Boolean = false,
    val showCursor: Boolean = true,
    val cursorStyle: String = CursorStyle.ROBOT.id,
    val cursorSize: String = CursorSize.SMALL.id,
    val alwaysFreeModels: Boolean = true,
    val fallbackOrder: String = ""
) {
    fun effectiveModel(): String =
        providerModel.trim().ifBlank { Providers.byId(provider).defaultModel }
    /** Model chain honouring Always use free models (OpenRouter). */
    fun effectiveModelChain(): List<String> =
        if (alwaysFreeModels && provider == "openrouter") {
            val chosen = providerModel.trim()
            if (FreeModels.isFree("openrouter", chosen))
                ProviderFailover.modelChainFor("openrouter", chosen)
            else FreeModels.OPENROUTER_FREE_VISION.take(4)
        } else if (provider == "openrouter") modelChain()
        else ProviderFailover.modelChainFor(provider, effectiveModel())
    fun effectiveBaseUrl(): String =
        // Hosted providers always use their official endpoint so a
        // tampered/custom base URL can never exfiltrate the API key.
        // Only custom/local providers honour the editable base URL.
        if (provider in setOf("custom", "ollama", "lmstudio", "vllm"))
            customBaseUrl.trim().ifBlank { Providers.byId(provider).defaultBaseUrl }.trimEnd('/')
        else Providers.byId(provider).defaultBaseUrl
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
        val VOICE_LANGUAGES = listOf("en-US", "en-IN", "ne-NP", "hi-IN", "es-ES", "fr-FR", "de-DE", "pt-BR", "ar-SA", "zh-CN", "ja-JP", "ko-KR", "ru-RU")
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
        includeScreenshot = prefs.getBoolean("include_screenshot", true),
        provider = prefs.getString("provider", "openrouter")!!,
        providerModel = prefs.getString("provider_model", "")!!,
        customBaseUrl = prefs.getString("custom_base_url", "")!!,
        agentMode = prefs.getString("agent_mode", AgentMode.DRIVE.id)!!,
        preferOfflineVoice = prefs.getBoolean("prefer_offline_voice", false),
        deciderEnabled = prefs.getBoolean("decider_enabled", false),
        deciderModel = prefs.getString("decider_model", "")!!,
        excludedApps = prefs.getString("excluded_apps", "")!!,
        appNotes = prefs.getString("app_notes", "")!!,
        brainServerEnabled = prefs.getBoolean("brain_server_enabled", false),
        onboardingSeen = prefs.getBoolean("onboarding_seen", false),
        showCursor = prefs.getBoolean("show_cursor", true),
        cursorStyle = CursorStyle.fromId(prefs.getString("cursor_style", CursorStyle.ROBOT.id)).id,
        cursorSize = CursorSize.fromId(prefs.getString("cursor_size", CursorSize.SMALL.id)).id,
        alwaysFreeModels = prefs.getBoolean("always_free_models", true),
        fallbackOrder = prefs.getString("fallback_order", "")!!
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
            .putString("provider", settings.provider)
            .putString("provider_model", settings.providerModel)
            .putString("custom_base_url", settings.customBaseUrl)
            .putString("agent_mode", settings.agentMode)
            .putBoolean("prefer_offline_voice", settings.preferOfflineVoice)
            .putBoolean("decider_enabled", settings.deciderEnabled)
            .putString("decider_model", settings.deciderModel)
            .putString("excluded_apps", settings.excludedApps)
            .putString("app_notes", settings.appNotes)
            .putBoolean("brain_server_enabled", settings.brainServerEnabled)
            .putBoolean("onboarding_seen", settings.onboardingSeen)
            .putBoolean("show_cursor", settings.showCursor)
            .putString("cursor_style", CursorStyle.fromId(settings.cursorStyle).id)
            .putString("cursor_size", CursorSize.fromId(settings.cursorSize).id)
            .putBoolean("always_free_models", settings.alwaysFreeModels)
            .putString("fallback_order", settings.fallbackOrder)
            .apply()
    }

    // Provider keys (OpenRouter actions, Soniox voice), each AES-GCM
    // encrypted under its own Android Keystore alias, like the original's
    // per-provider Keychain entries. Plaintext never touches disk or logs.
    fun hasApiKey(): Boolean = hasSecret(OPENROUTER_SECRET)
    fun saveApiKey(plain: String) = saveSecret(OPENROUTER_SECRET, plain)
    fun apiKey(): String? = secret(OPENROUTER_SECRET)
    fun clearApiKey() = saveApiKey("")

    // Per-provider keys (Freefall any-model). OpenRouter reuses its
    // original slot so existing installs keep their key.
    fun hasProviderKey(provider: String): Boolean =
        if (provider == "openrouter") hasApiKey() else hasSecret(slotFor(provider))
    fun saveProviderKey(provider: String, plain: String) {
        if (provider == "openrouter") saveApiKey(plain)
        else saveSecret(slotFor(provider), plain)
        clearProviderCooldown(provider) // new key: provider usable again
    }
    fun providerKey(provider: String): String? =
        if (provider == "openrouter") apiKey() else secret(slotFor(provider))
    fun clearProviderKey(provider: String) = saveProviderKey(provider, "")

    // Provider limit cooldowns (failover): provider -> epoch ms.
    fun cooldownUntil(provider: String): Long =
        prefs.getLong("cooldown_$provider", 0L)
    fun setCooldown(provider: String, untilMs: Long) {
        prefs.edit().putLong("cooldown_$provider", untilMs).apply()
    }
    // Provider health for Doctor: last success/error + failover history.
    fun recordProviderSuccess(provider: String) {
        prefs.edit().putString("health_ok_$provider",
            System.currentTimeMillis().toString()).apply()
    }
    fun recordProviderError(provider: String, plain: String, detail: String) {
        val now = System.currentTimeMillis()
        val history = (listOf("$now|$provider|$plain") +
            failoverHistory()).take(12)
        prefs.edit()
            .putString("health_err_$provider", "$now|$plain")
            .putString("health_detail_$provider", detail.take(500))
            .putString("failover_history", history.joinToString("\n"))
            .apply()
    }
    fun providerHealth(provider: String): Pair<Long?, Pair<Long, String>?> {
        val ok = prefs.getString("health_ok_$provider", null)?.toLongOrNull()
        val err = prefs.getString("health_err_$provider", null)?.let {
            val parts = it.split("|", limit = 2)
            (parts[0].toLongOrNull() ?: 0L) to parts.getOrElse(1) { "" }
        }
        return ok to err
    }
    fun failoverHistory(): List<String> =
        prefs.getString("failover_history", "")!!.lines()
            .filter { it.isNotBlank() }
    fun clearProviderCooldown(provider: String) {
        prefs.edit().remove("cooldown_$provider").apply()
    }
    fun activeCooldowns(nowMs: Long = System.currentTimeMillis()):
            List<Pair<String, Long>> =
        Providers.ALL.map { it.id to cooldownUntil(it.id) }
            .filter { it.second > nowMs }

    fun brainToken(): String {
        secret(BRAIN_SECRET)?.takeIf { it.isNotBlank() }?.let { return it }
        val token = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
            .joinToString("") { "%02x".format(it) }
        saveSecret(BRAIN_SECRET, token)
        return token
    }
    fun rotateBrainToken(): String {
        val token = ByteArray(32).also { java.security.SecureRandom().nextBytes(it) }
            .joinToString("") { "%02x".format(it) }
        saveSecret(BRAIN_SECRET, token)
        return token
    }

    private fun slotFor(provider: String) = SecretSlot(
        "provider_${provider.replace(Regex("[^a-z0-9]"), "_")}",
        "stardive_provider_${provider.replace(Regex("[^a-z0-9]"), "_")}_key"
    )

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
        val BRAIN_SECRET = SecretSlot("brain", "stardive_brain_key")
    }
}