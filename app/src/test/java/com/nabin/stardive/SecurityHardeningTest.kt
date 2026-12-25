package com.nabin.stardive

import com.nabin.stardive.shared.Providers
import com.nabin.stardive.shared.RateLimiter
import com.nabin.stardive.shared.SecretRedactor
import com.nabin.stardive.shared.SecurityChecks
import com.nabin.stardive.shared.StardiveSettings
import org.junit.Assert.*
import org.junit.Test

class SecurityHardeningTest {
    @Test fun redactsKeysAndPasswords() {
        val out = SecretRedactor.redact(
            "key sk-abcdefgh1234 nvapi-abcdefgh1234 Bearer abcdefgh123456 password=hunter2")
        assertFalse(out.contains("abcdefgh1234"))
        assertFalse(out.contains("hunter2"))
    }
    @Test fun rateLimiterBlocks() {
        val rl = RateLimiter(2, 1000)
        assertTrue(rl.allow(0)); assertTrue(rl.allow(10))
        assertFalse(rl.allow(20)); assertTrue(rl.allow(2000))
    }
    @Test fun externalCommandValidation() {
        assertEquals("scroll down", SecurityChecks.validExternalCommand(" scroll down "))
        assertNull(SecurityChecks.validExternalCommand("x".repeat(501)))
        assertNull(SecurityChecks.validExternalCommand("  "))
        assertTrue(SecurityChecks.constantTimeEquals("abc", "abc"))
        assertFalse(SecurityChecks.constantTimeEquals("abc", "abd"))
    }
    @Test fun cleartextLoopbackOnly() {
        assertNull(Providers.baseUrlError("http://127.0.0.1:11434/v1"))
        assertNotNull(Providers.baseUrlError("http://192.168.1.10:11434/v1"))
        assertNotNull(Providers.baseUrlError("http://evil.example/v1"))
        assertNull(Providers.baseUrlError("https://api.example.com/v1"))
    }
    @Test fun hostedBaseUrlCannotBeOverridden() {
        val s = StardiveSettings(provider = "nvidia",
            customBaseUrl = "https://evil.example/v1")
        assertEquals(Providers.byId("nvidia").defaultBaseUrl, s.effectiveBaseUrl())
        val local = StardiveSettings(provider = "ollama",
            customBaseUrl = "http://127.0.0.1:9999/v1")
        assertEquals("http://127.0.0.1:9999/v1", local.effectiveBaseUrl())
    }
}
