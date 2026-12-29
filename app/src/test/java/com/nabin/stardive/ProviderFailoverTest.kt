package com.nabin.stardive

import com.nabin.stardive.shared.ProviderFailover
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ProviderFailoverTest {
    @Test fun limitDetection() {
        assertTrue(ProviderFailover.isLimitError(429, "slow down"))
        assertTrue(ProviderFailover.isLimitError(402, "insufficient credits"))
        assertTrue(ProviderFailover.isLimitError(403, "quota exceeded"))
        assertFalse(ProviderFailover.isLimitError(403, "forbidden"))
        assertFalse(ProviderFailover.isLimitError(401, "bad key"))
        assertFalse(ProviderFailover.isLimitError(500, "server error"))
    }

    @Test fun cooldownLogic() {
        assertEquals(120_000L, ProviderFailover.cooldownMs(429, "x", 120))
        assertEquals(60_000L, ProviderFailover.cooldownMs(429, "rate limit", null))
        assertEquals(4 * 60 * 60 * 1000L,
            ProviderFailover.cooldownMs(429, "50 requests per day", null))
    }

    @Test fun classifyAllProviders() {
        val k = ProviderFailover.ErrorKind::class
        assertEquals(ProviderFailover.ErrorKind.TRANSIENT,
            ProviderFailover.classify(503, "Provider returned error"))
        assertEquals(ProviderFailover.ErrorKind.TRANSIENT,
            ProviderFailover.classify(502, "bad gateway"))
        assertEquals(ProviderFailover.ErrorKind.MODEL_UNAVAILABLE,
            ProviderFailover.classify(404, "No endpoints found for model"))
        assertEquals(ProviderFailover.ErrorKind.AUTH,
            ProviderFailover.classify(401, "invalid api key"))
        assertEquals(ProviderFailover.ErrorKind.NETWORK,
            ProviderFailover.classify(0, "Unable to resolve host"))
        assertEquals(ProviderFailover.ErrorKind.EMPTY,
            ProviderFailover.classify(502, "empty response"))
        assertEquals(ProviderFailover.ErrorKind.CONTENT_FILTER,
            ProviderFailover.classify(400, "content filter"))
        assertTrue(ProviderFailover.isFailoverError(503, "x"))
        assertTrue(ProviderFailover.isRetryable(504, "gateway timeout"))
        assertFalse(ProviderFailover.isRetryable(401, "bad key"))
        // Plain messages never contain raw status/JSON.
        val plain = ProviderFailover.plainMessage("OpenRouter", 503,
            "{\"error\":{\"message\":\"Provider returned error\"}}")
        assertEquals("OpenRouter is busy right now", plain)
        assertTrue(ProviderFailover.plainMessage("NVIDIA", 401, "x")
            .contains("Settings"))
    }

    @Test fun backoffAndModelChains() {
        assertEquals(800L, ProviderFailover.backoffMs(0))
        assertEquals(2400L, ProviderFailover.backoffMs(1, null, 400))
        assertEquals(5000L, ProviderFailover.backoffMs(0, 5))
        val chain = ProviderFailover.modelChainFor("nvidia",
            "nvidia/nemotron-3.5-super-vl-120b-a12b")
        assertEquals("nvidia/nemotron-3.5-super-vl-120b-a12b", chain.first())
        assertTrue(chain.size > 1)
        // A retired chosen model never enters the chain.
        val deadChain = ProviderFailover.modelChainFor("nvidia",
            "meta/llama-3.2-11b-vision-instruct")
        assertFalse(deadChain.any { it.contains("llama-3.2") })
        assertEquals("nvidia/nemotron-3.5-super-vl-120b-a12b",
            deadChain.first())
        assertTrue(ProviderFailover.modelChainFor("openrouter",
            "x/y:free").contains("openrouter/free"))
        assertTrue(ProviderFailover.modelChainFor("gemini",
            "gemini-2.5-flash").contains("gemini-2.5-flash-lite"))
    }

    @Test fun orderPersistenceAndMove() {
        val order = ProviderFailover.parseOrder("gemini,nvidia,bogus,gemini")
        assertEquals(listOf("gemini", "nvidia"), order.take(2))
        assertEquals(order.size, order.distinct().size)
        val moved = ProviderFailover.move(order, "nvidia", -1)
        assertEquals("nvidia", moved.first())
        assertEquals(moved, ProviderFailover.parseOrder(
            ProviderFailover.serialize(moved)))
        // Move at edge is a no-op.
        assertEquals(moved, ProviderFailover.move(moved, "nvidia", -1))
    }

    @Test fun candidatesFreeFilteringAndKeys() {
        val now = 1_000_000L
        // Always-free: paid filtered, keyless excluded, cooldown excluded,
        // current excluded; order NVIDIA > Gemini > OpenRouter > local > Demo.
        val c = ProviderFailover.candidates(
            savedOrderCsv = "", alwaysFree = true, currentProvider = "nvidia",
            hasKey = { it in setOf("nvidia", "gemini", "openai") },
            cooldownUntil = { if (it == "gemini") now + 60_000 else 0L },
            nowMs = now)
        assertEquals(listOf("ollama", "lmstudio", "vllm", "demo"), c)
        val c2 = ProviderFailover.candidates(
            "", true, "nvidia",
            hasKey = { it in setOf("nvidia", "gemini", "openrouter", "openai") },
            cooldownUntil = { 0L }, nowMs = now)
        assertEquals(listOf("gemini", "openrouter", "ollama", "lmstudio",
            "vllm", "demo"), c2)
        // Free OFF: paid providers with keys join in saved order.
        val c3 = ProviderFailover.candidates(
            "", false, "nvidia",
            hasKey = { it in setOf("nvidia", "openai", "anthropic") },
            cooldownUntil = { 0L }, nowMs = now)
        assertEquals(listOf("openai", "anthropic", "ollama", "lmstudio",
            "vllm", "custom", "demo"), c3)
        // Custom order honoured.
        val c4 = ProviderFailover.candidates(
            "openrouter,gemini,nvidia", true, "nvidia",
            hasKey = { true }, cooldownUntil = { 0L }, nowMs = now)
        assertEquals(listOf("openrouter", "gemini"), c4.take(2))
    }
}
