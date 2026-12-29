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

    enum class ErrorKind { LIMIT, TRANSIENT, MODEL_UNAVAILABLE, AUTH,
        NETWORK, EMPTY, CONTENT_FILTER, BAD_REQUEST, UNKNOWN }

    /** Classify ANY provider failure (all providers, incl. Soniox). */
    fun classify(statusCode: Int, message: String?): ErrorKind {
        val m = message.orEmpty().lowercase()
        val quotaWords = listOf("rate limit", "rate_limit", "quota",
            "too many requests", "limit reached", "billing", "insufficient",
            "credits", "exhausted", "resource_exhausted", "per day", "daily")
        return when {
            // Retired model (NVIDIA end-of-life answers 410 Gone with
            // "has reached its end of life ... no longer available").
            statusCode == 410 || listOf("end of life", "no longer available",
                "model retired", "has been retired").any { it in m } ->
                ErrorKind.MODEL_UNAVAILABLE
            statusCode == 429 || (statusCode in setOf(400, 402, 403) &&
                quotaWords.any { it in m }) -> ErrorKind.LIMIT
            statusCode in setOf(401, 403) || listOf("invalid api key",
                "invalid_api_key", "unauthorized", "authentication",
                "api key not valid", "permission denied").any { it in m } ->
                ErrorKind.AUTH
            statusCode == 404 || listOf("no endpoints", "not found",
                "model unavailable", "model_not_found", "does not exist",
                "no available provider",
                "not a valid model").any { it in m } ->
                ErrorKind.MODEL_UNAVAILABLE
            listOf("content filter", "content_filter", "safety filter",
                "blocked by safety", "refused").any { it in m } ->
                ErrorKind.CONTENT_FILTER
            listOf("empty response", "no actions", "no content").any { it in m } ->
                ErrorKind.EMPTY
            statusCode in setOf(408, 425, 500, 502, 503, 504, 529) ||
                listOf("overloaded", "temporarily", "service unavailable",
                    "bad gateway", "gateway timeout", "internal error",
                    "provider returned", "upstream").any { it in m } ->
                ErrorKind.TRANSIENT
            statusCode == 0 || listOf("network", "timeout", "timed out",
                "unable to resolve", "connection", "socket", "dns",
                "malformed", "unexpected end").any { it in m } ->
                ErrorKind.NETWORK
            statusCode in 400..499 -> ErrorKind.BAD_REQUEST
            else -> ErrorKind.UNKNOWN
        }
    }

    fun isLimitError(statusCode: Int, message: String?): Boolean =
        classify(statusCode, message) == ErrorKind.LIMIT

    /** Every classified failure can fail over to another keyed provider. */
    fun isFailoverError(statusCode: Int, message: String?): Boolean =
        classify(statusCode, message) != ErrorKind.UNKNOWN || statusCode != 0

    fun isRetryable(statusCode: Int, message: String?): Boolean =
        classify(statusCode, message) in setOf(
            ErrorKind.TRANSIENT, ErrorKind.NETWORK, ErrorKind.EMPTY)

    /** Plain user message — never raw JSON/status text. */
    fun plainMessage(providerLabel: String, statusCode: Int,
                     message: String?): String =
        when (classify(statusCode, message)) {
            ErrorKind.LIMIT -> "$providerLabel hit its request limit"
            ErrorKind.TRANSIENT -> "$providerLabel is busy right now"
            ErrorKind.MODEL_UNAVAILABLE ->
                "That $providerLabel model is no longer available"
            ErrorKind.AUTH -> "$providerLabel rejected the key — re-check " +
                "your $providerLabel key in Settings → API Keys"
            ErrorKind.NETWORK ->
                "Couldn't reach $providerLabel — check your internet connection"
            ErrorKind.EMPTY -> "$providerLabel returned an empty reply"
            ErrorKind.CONTENT_FILTER ->
                "$providerLabel blocked that request with its safety filter"
            ErrorKind.BAD_REQUEST ->
                "$providerLabel couldn't accept that request — try another model"
            ErrorKind.UNKNOWN -> "$providerLabel had a problem"
        }

    /** Backoff before retry attempt 1,2 (jitter supplied 0..400ms). */
    fun backoffMs(attempt: Int, retryAfterSeconds: Long? = null,
                  jitterMs: Long = 0): Long {
        if (retryAfterSeconds != null && retryAfterSeconds in 1..30) {
            return retryAfterSeconds * 1000
        }
        val base = when (attempt) { 0 -> 800L; 1 -> 2_000L; else -> 4_000L }
        return base + jitterMs.coerceIn(0, 400)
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
        return when {
            daily -> 4 * 60 * 60 * 1000L
            classify(statusCode, message) == ErrorKind.AUTH ->
                30 * 60 * 1000L // skipped until key re-checked/changed
            classify(statusCode, message) == ErrorKind.MODEL_UNAVAILABLE ->
                10 * 60 * 1000L
            classify(statusCode, message) == ErrorKind.TRANSIENT ->
                2 * 60 * 1000L
            else -> 60_000L
        }
    }

    /**
     * Models that answered model-unavailable (410/404) this session.
     * Skipped permanently until the app restarts — a retired model
     * will not come back mid-command, so never retry it.
     */
    object DeadModels {
        private val dead = mutableSetOf<String>()
        private fun key(provider: String, model: String) =
            provider.lowercase() + "|" + model.trim().lowercase()
        @Synchronized fun mark(provider: String, model: String) {
            dead += key(provider, model)
        }
        @Synchronized fun isDead(provider: String, model: String): Boolean =
            key(provider, model) in dead
        @Synchronized fun filter(provider: String,
                                   models: List<String>): List<String> =
            models.filter { !isDead(provider, it) }
        @Synchronized fun clear() = dead.clear()
    }

    /**
     * Last-resort guard for anything shown in the main UI: raw
     * provider payloads (JSON, status dumps) become plain language.
     * Raw detail belongs in Diagnostics only.
     */
    fun sanitizeUserMessage(message: String): String {
        val m = message.trim()
        val looksRaw = m.contains("{") || m.contains("}") ||
            Regex("(?i)\\b(http|status)\\s*[:=]?\\s*\\d{3}\\b").containsMatchIn(m) ||
            Regex("(?i)\\b\\d{3}\\s*:\\s*\\{").containsMatchIn(m)
        return if (looksRaw)
            "The model provider had a problem — details are in " +
                "Settings → Diagnostics. Try again, or check " +
                "Settings → Doctor."
        else m
    }

    /** Alternate models to try inside the same provider before failover. */
    fun modelChainFor(provider: String, chosen: String): List<String> {
        val alternates = when (provider) {
            "openrouter" -> listOf("openrouter/free") +
                FreeModels.OPENROUTER_FREE_VISION
            "nvidia" -> FreeModels.NVIDIA_FREE_VISION
            "gemini" -> FreeModels.GEMINI_FREE
            else -> emptyList()
        }
        // Known-retired and session-dead models are never tried, and
        // never eat a chain slot a live alternate could use.
        return (listOf(chosen) + alternates).map { it.trim() }
            .filter { it.isNotBlank() && !FreeModels.isRetired(provider, it) }
            .distinct()
            .let { DeadModels.filter(provider, it) }
            .take(4)
    }

    fun defaultModelFor(provider: String): String = when (provider) {
        "openrouter" -> FreeModels.OPENROUTER_FREE_VISION.first()
        "gemini" -> FreeModels.GEMINI_FREE.first()
        "nvidia" -> FreeModels.NVIDIA_FREE_VISION.first()
        else -> Providers.byId(provider).defaultModel
    }
}
