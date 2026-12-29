package com.nabin.stardive

import com.nabin.stardive.shared.FreeModels
import com.nabin.stardive.shared.StardiveSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FreeModelsTest {
    @Test fun freeClassification() {
        assertTrue(FreeModels.isFree("openrouter", "google/gemma-4-31b-it:free"))
        assertTrue(FreeModels.isFree("openrouter", "openrouter/free"))
        assertTrue(FreeModels.isFree("gemini", "gemini-2.5-flash"))
        assertTrue(FreeModels.isFree("gemini", "gemini-2.5-flash-lite"))
        assertTrue(FreeModels.isFree("nvidia", "nvidia/nemotron-3.5-super-vl-120b-a12b"))
        // Retired NVIDIA models are never usable, free toggle or not.
        assertFalse(FreeModels.isFree("nvidia", "meta/llama-3.2-90b-vision-instruct"))
        assertFalse(FreeModels.isFree("nvidia", "meta/llama-3.2-11b-vision-instruct"))
        assertTrue(FreeModels.isFree("ollama", "llama3.1"))
        assertTrue(FreeModels.isFree("lmstudio", "local-model"))
        assertTrue(FreeModels.isFree("demo", "demo"))
        assertTrue(FreeModels.isFree("custom", "x", "http://127.0.0.1:11434/v1"))
    }

    @Test fun paidClassification() {
        assertFalse(FreeModels.isFree("openrouter", "deepseek/deepseek-v4.1-flash-1214"))
        assertFalse(FreeModels.isFree("openai", "gpt-5-mini"))
        assertFalse(FreeModels.isFree("anthropic", "claude-sonnet-4-5"))
        assertFalse(FreeModels.isFree("gemini", "gemini-2.5-pro"))
        assertFalse(FreeModels.isFree("custom", "x", "https://api.example.com/v1"))
        assertFalse(FreeModels.providerCanBeFree("openai"))
        assertFalse(FreeModels.providerCanBeFree("anthropic"))
    }

    @Test fun autoSwitchPreference() {
        // By real free limits: NVIDIA, then Gemini Flash-Lite, then
        // OpenRouter :free, then Demo.
        assertEquals("nvidia", FreeModels.enforce("openai", "gpt-5-mini") { true }.provider)
        assertEquals("gemini",
            FreeModels.enforce("openai", "gpt-5-mini") { it != "nvidia" }.provider)
        assertEquals("gemini-2.5-flash-lite",
            FreeModels.enforce("openai", "gpt-5-mini") { it == "gemini" }.model)
        assertEquals("openrouter",
            FreeModels.enforce("anthropic", "claude-sonnet-4-5") {
                it == "openrouter" }.provider)
        assertEquals("demo",
            FreeModels.enforce("openai", "gpt-5-mini") { false }.provider)
        // A free selection is kept untouched.
        val kept = FreeModels.enforce("nvidia",
            "nvidia/nemotron-3.5-super-vl-120b-a12b") { false }
        assertFalse(kept.switched)
        assertEquals("nvidia", kept.provider)
        // A saved retired selection migrates to the live default.
        val migrated = FreeModels.enforce("nvidia",
            "meta/llama-3.2-11b-vision-instruct") { false }
        assertTrue(migrated.switched)
        assertEquals("nvidia", migrated.provider)
        assertEquals(FreeModels.NVIDIA_FREE_VISION.first(), migrated.model)
        assertTrue(migrated.notice!!.contains("retired"))
    }

    @Test fun defaultOnAndFreeChain() {
        assertTrue(StardiveSettings().alwaysFreeModels)
        val chain = StardiveSettings(provider = "openrouter").effectiveModelChain()
        assertTrue(chain.isNotEmpty())
        assertTrue(chain.all { FreeModels.isFree("openrouter", it) })
        val paid = StardiveSettings(provider = "openrouter",
            alwaysFreeModels = false).effectiveModelChain()
        assertEquals(StardiveSettings.AUTOMATIC_MODELS, paid)
    }
}
