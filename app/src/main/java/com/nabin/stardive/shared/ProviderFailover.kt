package com.nabin.stardive.shared

/**
 * Automatic provider failover + user-configurable fallback order
 * (v1.3.4) pure logic. Default order follows real free limits:
 * NVIDIA (~40/min) → Gemini Flash-Lite (~500/day) → OpenRouter :free
 * (50/day) → local → Demo. Paid providers sit after free routes in the
 * saved order and are filtered out while Always use free models is on.
 */
object ProviderFailover {
    val DEFAULT_ORDER = listOf(
        "nvidia", "gemini", "openrouter", "openai", "anthropic",
        "ollama", "lmstudio", "vllm", "custom", "demo"
    )
    val RECOMMENDED_FREE_ORDER = listOf(
        "nvidia", "gemini", "openrouter", "ollama", "lmstudio", "vllm", "demo"
    )

    fun parseOrder(csv: String): List<String> {
        val saved = csv.split(',').map { it.trim().lowercase() }
            .filter { id -> Providers.ALL.any { it.id == id } }.distinct()
        return saved + DEFAULT_ORDER.filter { it !in saved }
    }

    fun serialize(order: List<String>): String = parseOrder(order.joinToString(","))
        .joinToString(",")

    fun move(order: List<String>, id: String, delta: Int): List<String> {
        val list = parseOrder(order.joinToString(",")).toMutableList()
        val from = list.indexOf(id)
        if (from < 0) return list
        val to = (from + delta).coerceIn(0, list.lastIndex)
        list.removeAt(from); list.add(to, id)
        return list
    }

    /**
     * Effective failover candidates in priority order: only providers
     * with a saved key (local/Demo need none), paid filtered out while
     * Always-free is on, current provider excluded (already tried),
     * providers in cooldown excluded.
     */
    fun candidates(
        savedOrderCsv: String,
        alwaysFree: Boolean,
        currentProvider: String,
        hasKey: (String) -> Boolean,
        cooldownUntil: (String) -> Long,
        nowMs: Long,
        baseUrl: String = ""
    ): List<String> = parseOrder(savedOrderCsv).filter { id ->
        id != currentProvider &&
            cooldownUntil(id) <= nowMs &&
            (!Providers.byId(id).needsKey || hasKey(id)) &&
            (!alwaysFree || FreeModels.providerCanBeFree(id, baseUrl))
    }

    /** Providers shown in the fallback-order editor. */
    fun editableProviders(hasKey: (String) -> Boolean): List<String> =
        Providers.ALL.map { it.id }
            .filter { !Providers.byId(it).needsKey || hasKey(it) }

    fun isLimitError(statusCode: Int, message: String?): Boolean {
        if (statusCode == 429) return true
        val m = message.orEmpty().lowercase()
        val quotaWords = listOf("rate limit", "rate_limit", "quota",
            "too many requests", "limit reached", "billing", "insufficient",
            "credits", "exhausted", "resource_exhausted")
        return statusCode in setOf(402, 403) && quotaWords.any { it in m } ||
            quotaWords.any { it in m } && statusCode in setOf(400, 429)
    }

    /** Cooldown: Retry-After wins; daily quota longer; default 60s. */
    fun cooldownMs(statusCode: Int, message: String?,
                   retryAfterSeconds: Long?): Long {
        if (retryAfterSeconds != null && retryAfterSeconds > 0) {
            return retryAfterSeconds * 1000
        }
        val m = message.orEmpty().lowercase()
        val daily = listOf("per day", "daily", "requests per day", "rpd",
            "quota exceeded for metric").any { it in m }
        return if (daily) 4 * 60 * 60 * 1000L else 60_000L
    }

    fun defaultModelFor(provider: String): String = when (provider) {
        "openrouter" -> FreeModels.OPENROUTER_FREE_VISION.first()
        "gemini" -> FreeModels.GEMINI_FREE.first()
        "nvidia" -> FreeModels.NVIDIA_FREE_VISION.first()
        else -> Providers.byId(provider).defaultModel
    }
}
