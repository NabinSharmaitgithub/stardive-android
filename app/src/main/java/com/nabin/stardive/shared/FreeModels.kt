package com.nabin.stardive.shared

/**
 * "Always use free models" (v1.3.4) pure logic. Classification is
 * conservative: anything not known-free is treated as paid and blocked
 * while the toggle is on. Free tiers can be rate-limited and providers
 * may use free-tier traffic to improve their models — see README.
 */
object FreeModels {
    /** Curated OpenRouter free vision models (checked 2026-12-25).
     *  The list changes often; any model ending in :free is accepted. */
    val OPENROUTER_FREE_VISION = listOf(
        "nvidia/nemotron-3.5-super-vl:free",
        "google/gemma-4-31b-it:free",
        "google/gemma-4-26b-a4b-it:free",
        "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning:free",
        "openrouter/free"
    )
    /** Flash-Lite first: ~500/day free vs ~20/day for newest Flash. */
    val GEMINI_FREE = listOf("gemini-2.5-flash-lite", "gemini-2.5-flash")
    /**
     * Curated NVIDIA free-endpoint vision models (re-checked
     * 2026-12-29 against live GET integrate.api.nvidia.com/v1/models:
     * both Llama 3.2 vision IDs are gone from the catalog — 11B
     * retired 2026-11-05, 90B retired 2026-11-16, both now HTTP 410).
     * The list is curated, never fetched raw, because /v1/models also
     * lists models without a free endpoint. Free = rate-limited
     * (~40 req/min, no published daily cap), not credits (ended 2025).
     */
    val NVIDIA_FREE_VISION = listOf(
        "nvidia/nemotron-3.5-super-vl-120b-a12b",
        "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning",
        "google/gemma-3-12b-it"
    )

    /**
     * Known-retired model IDs per provider (HTTP 410 Gone / end of
     * life). Never offered, never tried: a saved selection pointing
     * at one is auto-switched to the live default (see migrateRetired)
     * and model chains filter these out.
     */
    val RETIRED_MODELS: Map<String, Set<String>> = mapOf(
        "nvidia" to setOf(
            "meta/llama-3.2-11b-vision-instruct", // EOL 2026-11-05
            "meta/llama-3.2-90b-vision-instruct", // EOL 2026-11-16
            "nvidia/llama-3.1-nemotron-nano-vl-8b-v1",
            "meta/llama-4-maverick-17b-128e-instruct",
            "meta/llama-3.3-70b-instruct",
            "meta/llama-3.1-70b-instruct",
            "meta/llama-3.1-8b-instruct"
        )
    )

    fun isRetired(provider: String, model: String): Boolean =
        model.trim().lowercase() in
            (RETIRED_MODELS[provider.lowercase()] ?: emptySet())

    /** Live default a retired selection migrates to, or null. */
    fun retiredReplacement(provider: String, model: String): String? =
        if (!isRetired(provider, model)) null
        else when (provider.lowercase()) {
            "nvidia" -> NVIDIA_FREE_VISION.first()
            "openrouter" -> OPENROUTER_FREE_VISION.first()
            "gemini" -> GEMINI_FREE.first()
            else -> Providers.byId(provider).defaultModel
        }

    /**
     * Auto-switch a saved retired selection to the live default for
     * the same provider. Runs regardless of Always-use-free-models:
     * a retired model can never answer again.
     */
    fun migrateRetired(provider: String, model: String): Route {
        val replacement = retiredReplacement(provider, model)
            ?: return Route(provider, model, false, null)
        return Route(provider, replacement, true,
            "“$model” was retired by ${Providers.byId(provider).label} " +
                "and no longer answers — switched to $replacement.")
    }

    /** Honest per-provider free limit label (checked 2026-12-25). */
    fun limitLabel(provider: String): String = when (provider.lowercase()) {
        "nvidia" -> "Free (rate-limited): ~40 req/min, no daily cap published. Trial terms."
        "gemini" -> "Free tier: Flash-Lite ~500/day, newest Flash ~20/day (per project)."
        "openrouter" -> "Free: 50 req/day (20/min); 1,000/day if you ever bought $10+ credits."
        in LOCAL_PROVIDERS -> "Free: your own computer, unlimited."
        "demo" -> "Free: offline, unlimited."
        else -> ""
    }
    val LOCAL_PROVIDERS = setOf("ollama", "lmstudio", "vllm")

    fun isFree(provider: String, model: String, baseUrl: String = ""): Boolean {
        if (isRetired(provider, model)) return false
        val m = model.trim().lowercase()
        return when (provider.lowercase()) {
            "demo" -> true
            in LOCAL_PROVIDERS -> true
            "custom" -> baseUrl.isNotBlank() && Providers.isLocalBaseUrl(baseUrl)
            "nvidia" -> true // NIM free endpoints, rate-limited
            "gemini" -> m in GEMINI_FREE ||
                (m.startsWith("gemini-") && "flash" in m && "pro" !in m)
            "openrouter" -> m.endsWith(":free") || m == "openrouter/free"
            else -> false // openai, anthropic, unknown: paid
        }
    }

    /** Provider itself can be free for some model (picker gating). */
    fun providerCanBeFree(provider: String, baseUrl: String = ""): Boolean =
        when (provider.lowercase()) {
            "openrouter", "gemini", "nvidia", "demo" -> true
            in LOCAL_PROVIDERS -> true
            "custom" -> baseUrl.isNotBlank() && Providers.isLocalBaseUrl(baseUrl)
            else -> false
        }

    fun providerNote(provider: String): String = when (provider.lowercase()) {
        "openrouter" -> ":free models only"
        "gemini" -> "free tier"
        "nvidia" -> "free (rate-limited, ~40/min)"
        in LOCAL_PROVIDERS -> "free, your computer"
        "demo" -> "free, offline"
        "custom" -> "free only on local/LAN URL"
        else -> "paid — blocked by Always use free models"
    }

    fun blockMessage(provider: String, model: String): String =
        "“$model” on ${Providers.byId(provider).label} is not a free model, " +
            "and Always use free models is on. Pick a :free OpenRouter model, " +
            "Gemini Flash-Lite, NVIDIA (free, rate-limited), a local model or Demo — " +
            "or turn the toggle off in Settings → Models."

    data class Route(val provider: String, val model: String,
                     val switched: Boolean, val notice: String?)

    /**
     * Best available free route from saved keys, by real free limits:
     * NVIDIA (~40/min) → Gemini Flash-Lite (~500/day) → OpenRouter
     * :free (50/day) → local → Demo.
     */
    fun bestFreeRoute(hasKey: (String) -> Boolean,
                      localConfigured: Boolean = false): Route = when {
        hasKey("nvidia") -> Route("nvidia",
            NVIDIA_FREE_VISION.first(), true,
            "Switched to NVIDIA Nemotron 3.5 Super VL (free, rate-limited " +
                "~40/min) — Always use free models is on.")
        hasKey("gemini") -> Route("gemini", GEMINI_FREE.first(), true,
            "Switched to Gemini Flash-Lite (free tier, ~500/day) — " +
                "Always use free models is on.")
        hasKey("openrouter") -> Route("openrouter",
            OPENROUTER_FREE_VISION.first(), true,
            "Switched to OpenRouter ${OPENROUTER_FREE_VISION.first()} " +
                "(free, 50/day) — Always use free models is on.")
        localConfigured -> Route("ollama",
            Providers.byId("ollama").defaultModel, true,
            "Switched to your local model — Always use free models is on.")
        else -> Route("demo", "demo", true,
            "Switched to Demo (no free key saved yet) — add a free NVIDIA, " +
                "Gemini or OpenRouter key in Settings → API Keys.")
    }

    /** Keep a free selection; auto-switch a paid one. */
    fun enforce(provider: String, model: String, baseUrl: String = "",
                hasKey: (String) -> Boolean): Route =
        if (isRetired(provider, model)) migrateRetired(provider, model)
        else if (isFree(provider, model, baseUrl)) Route(provider, model, false, null)
        else bestFreeRoute(hasKey,
            localConfigured = Providers.isLocalBaseUrl(baseUrl))
}
