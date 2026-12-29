package com.nabin.stardive

import com.nabin.stardive.shared.AgentState
import com.nabin.stardive.shared.DiagnosticsLog
import com.nabin.stardive.shared.FreeModels
import com.nabin.stardive.shared.ProviderFailover
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Regression tests for the 2026-12-29 phone bug: NVIDIA answered
 * HTTP 410 for a retired Llama 3.2 vision model in the fallback
 * chain and the raw JSON reached the home screen.
 */
class RetiredModelTest {
    // Exact payload shape from Nabin's screenshot.
    private val gone410 = "NVIDIA 410: {\"type\":\"about:blank\"," +
        "\"title\":\"Gone\",\"status\":410,\"detail\":\"The model " +
        "'meta/llama-3.2-11b-vision-instruct' has reached its end " +
        "of life on 2026-11-05T09:00:00Z and is no longer available.\"}"

    @Test fun gone410ClassifiesAsModelUnavailable() {
        assertEquals(ProviderFailover.ErrorKind.MODEL_UNAVAILABLE,
            ProviderFailover.classify(410, gone410))
        assertEquals(ProviderFailover.ErrorKind.MODEL_UNAVAILABLE,
            ProviderFailover.classify(404, "model not found"))
        // 410 is a failover trigger, never a same-model retry.
        assertTrue(ProviderFailover.isFailoverError(410, gone410))
        assertFalse(ProviderFailover.isRetryable(410, gone410))
    }

    @Test fun plainMessageHasNoRawJson() {
        val plain = ProviderFailover.plainMessage("NVIDIA", 410, gone410)
        assertEquals("That NVIDIA model is no longer available", plain)
        assertFalse(plain.contains("{"))
        assertFalse(plain.contains("410"))
        assertFalse(plain.contains("end of life"))
    }

    @Test fun sanitizeBlocksRawPayloadsFromUi() {
        val raw = "Model meta/llama-3.2-11b-vision-instruct failed: $gone410"
        val safe = ProviderFailover.sanitizeUserMessage(raw)
        assertFalse(safe.contains("{"))
        assertFalse(safe.contains("410"))
        assertTrue(safe.contains("Diagnostics"))
        // Plain messages pass through untouched.
        assertEquals("NVIDIA is busy right now",
            ProviderFailover.sanitizeUserMessage("NVIDIA is busy right now"))
    }

    @Test fun diagnosticsRawDetailNeverMirrorsToMainUi() {
        DiagnosticsLog.clear()
        AgentState.update { it.copy(lastError = "") }
        DiagnosticsLog.log(
            "Model meta/llama-3.2-11b-vision-instruct failed: $gone410",
            isError = true)
        // Raw detail is in diagnostics entries only…
        assertTrue(DiagnosticsLog.entries.value.first().message
            .contains("410"))
        // …and NOT on the main UI error line.
        assertEquals("", AgentState.state.value.lastError)
        // An explicit plain user message does reach the UI, sanitized.
        DiagnosticsLog.log("detail $gone410", isError = true,
            userMessage = "That NVIDIA model is no longer available")
        assertEquals("That NVIDIA model is no longer available",
            AgentState.state.value.lastError)
        DiagnosticsLog.clear()
    }

    @Test fun noRetiredModelInAnyDefaultList() {
        val all = FreeModels.NVIDIA_FREE_VISION +
            FreeModels.OPENROUTER_FREE_VISION + FreeModels.GEMINI_FREE
        assertTrue(all.none { FreeModels.isRetired("nvidia", it) })
        assertFalse(FreeModels.NVIDIA_FREE_VISION
            .any { it.contains("llama-3.2") })
    }

    @Test fun savedRetiredSelectionMigrates() {
        val route = FreeModels.migrateRetired("nvidia",
            "meta/llama-3.2-90b-vision-instruct")
        assertTrue(route.switched)
        assertEquals(FreeModels.NVIDIA_FREE_VISION.first(), route.model)
        assertTrue(route.notice!!.contains("retired"))
        val kept = FreeModels.migrateRetired("nvidia",
            "nvidia/nemotron-3.5-super-vl-120b-a12b")
        assertFalse(kept.switched)
    }

    @Test fun deadModelSkippedForSessionAndChainContinues() {
        ProviderFailover.DeadModels.clear()
        try {
            val before = ProviderFailover.modelChainFor("nvidia",
                "nvidia/nemotron-3.5-super-vl-120b-a12b")
            assertTrue(before.size >= 3)
            // Simulate the 410 on the first model: mark dead, the
            // chain for the same command continues with live models.
            ProviderFailover.DeadModels.mark("nvidia", before.first())
            val after = ProviderFailover.modelChainFor("nvidia",
                "nvidia/nemotron-3.5-super-vl-120b-a12b")
            assertFalse(after.contains(before.first()))
            assertEquals(before[1], after.first())
            assertTrue(after.isNotEmpty())
        } finally {
            ProviderFailover.DeadModels.clear()
        }
    }
}
