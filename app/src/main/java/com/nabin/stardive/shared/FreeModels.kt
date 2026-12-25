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
     * Curated NVIDIA free-endpoint vision models (checked 2026-12-25).
     * NVIDIA /v1/models also lists models WITHOUT a free endpoint, so
     * this list is curated, never fetched raw. Free = rate-limited
     * (~40 req/min, no published daily cap), not credits (ended 2025).
     */
    val NVIDIA_FREE_VISION = listOf(
        "nvidia/nemotron-3.5-super-vl-120b-a12b",
        "meta/llama-3.2-90b-vision-instruct",
        "meta/llama-3.2-11b-vision-instruct",
        "nvidia/nemotron-3-nano-omni-30b-a3b-reasoning"
    )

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
        if (isFree(provider, model, baseUrl)) Route(provider, model, false, null)
        else bestFreeRoute(hasKey,
            localConfigured = Providers.isLocalBaseUrl(baseUrl))
}
