package com.nabin.stardive

import com.nabin.stardive.core.actionmodels.AgentAction
import com.nabin.stardive.core.actionmodels.LocalCommands
import com.nabin.stardive.shared.AgentMode
import com.nabin.stardive.shared.CursorLogic
import com.nabin.stardive.shared.CursorPhase
import com.nabin.stardive.shared.CursorState
import com.nabin.stardive.shared.AppNotes
import com.nabin.stardive.shared.DeciderHeuristic
import com.nabin.stardive.shared.DemoScript
import com.nabin.stardive.shared.ExcludeList
import com.nabin.stardive.shared.Providers
import com.nabin.stardive.shared.Risk
import com.nabin.stardive.shared.SafetyGate
import com.nabin.stardive.shared.ScreenChange
import com.nabin.stardive.shared.SessionEvent
import com.nabin.stardive.shared.SessionLogFormat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FreefallParityTest {

    @Test fun vendorModelParses() {
        assertEquals("openai" to "gpt-5-mini", Providers.parseVendorModel("openai:gpt-5-mini"))
        assertEquals("openrouter" to "anthropic/claude-x",
            Providers.parseVendorModel("openrouter:anthropic/claude-x"))
        assertEquals(null, Providers.parseVendorModel("nonsense"))
        assertEquals(null, Providers.parseVendorModel("openai:"))
        assertEquals("nvidia" to "meta/llama-3.2-90b-vision-instruct",
            Providers.parseVendorModel("nvidia:meta/llama-3.2-90b-vision-instruct"))
    }

    @Test fun nvidiaPreset() {
        val spec = Providers.byId("nvidia")
        assertEquals("NVIDIA", spec.label)
        assertEquals("https://integrate.api.nvidia.com/v1", spec.defaultBaseUrl)
        assertEquals("nvidia/nemotron-3.5-super-vl-120b-a12b", spec.defaultModel)
        assertTrue(spec.needsKey)
        assertEquals(com.nabin.stardive.shared.ProviderSpec.Kind.OPENAI_COMPAT, spec.kind)
        assertEquals(null, Providers.baseUrlError(spec.defaultBaseUrl))
    }

    @Test fun localBaseUrls() {
        assertTrue(Providers.isLocalBaseUrl("http://127.0.0.1:11434/v1"))
        assertFalse(Providers.isLocalBaseUrl("http://192.168.1.10:1234/v1"))
        assertFalse(Providers.isLocalBaseUrl("http://10.0.0.5:8000/v1"))
        assertFalse(Providers.isLocalBaseUrl("http://example.com/v1"))
        assertEquals(null, Providers.baseUrlError("https://api.openai.com/v1"))
        assertTrue(Providers.baseUrlError("http://example.com/v1") != null)
        assertEquals(null, Providers.baseUrlError("http://127.0.0.1:11434/v1"))
    }

    @Test fun modes() {
        assertTrue(AgentMode.DRIVE.acts)
        assertTrue(AgentMode.BACKGROUND.acts)
        assertFalse(AgentMode.DRY_RUN.acts)
        assertFalse(AgentMode.GUIDE.acts)
        assertEquals(AgentMode.DRY_RUN, AgentMode.fromId("dry"))
        assertEquals(AgentMode.DRIVE, AgentMode.fromId("bogus"))
    }

    @Test fun safetyGate() {
        assertEquals(Risk.ALWAYS_CONFIRM, SafetyGate.classify("Pay now"))
        assertEquals(Risk.ALWAYS_CONFIRM, SafetyGate.classify("Enter password"))
        assertEquals(Risk.RISKY, SafetyGate.classify("Send"))
        assertEquals(Risk.RISKY, SafetyGate.classify("Delete"))
        assertEquals(Risk.SAFE, SafetyGate.classify("Search"))
        assertEquals(Risk.SAFE, SafetyGate.classify(null))
        // Always-confirm ignores skip; risky respects it.
        assertTrue(SafetyGate.needsCountdown(Risk.ALWAYS_CONFIRM, true, 3))
        assertFalse(SafetyGate.needsCountdown(Risk.RISKY, true, 3))
        assertTrue(SafetyGate.needsCountdown(Risk.RISKY, false, 3))
        assertFalse(SafetyGate.needsCountdown(Risk.SAFE, false, 3))
    }

    @Test fun instantGrammar() {
        assertEquals(AgentAction.Scroll("left"), LocalCommands.match("scroll left"))
        assertEquals(AgentAction.Next, LocalCommands.match("next tab"))
        assertEquals(AgentAction.Previous, LocalCommands.match("previous page"))
        assertEquals(AgentAction.Zoom(true), LocalCommands.match("zoom in"))
        assertEquals(AgentAction.Zoom(false), LocalCommands.match("please zoom out"))
        assertEquals(AgentAction.Volume("up"), LocalCommands.match("volume up"))
        assertEquals(AgentAction.Flashlight(true), LocalCommands.match("flashlight on"))
        assertEquals(AgentAction.RepeatLast, LocalCommands.match("again"))
        assertEquals(AgentAction.RepeatLast, LocalCommands.match("a little more"))
        assertEquals(AgentAction.OpenApp("calculator"), LocalCommands.match("open calculator"))
        assertEquals(AgentAction.Enter, LocalCommands.match("press enter"))
        // Model tasks are not swallowed.
        assertEquals(null, LocalCommands.match("open calculator and calculate five times five"))
        assertEquals(null, LocalCommands.match("stop the timer"))
    }

    @Test fun deciderHeuristic() {
        assertTrue(DeciderHeuristic.isForAgent("open settings"))
        assertTrue(DeciderHeuristic.isForAgent("scroll down"))
        assertFalse(DeciderHeuristic.isForAgent("the weather is nice"))
        assertTrue(DeciderHeuristic.isRisky("Send"))
        assertFalse(DeciderHeuristic.isRisky("Search"))
    }

    @Test fun demoScript() {
        assertTrue(DemoScript.linesFor("scroll down").any { it.contains("scroll") })
        assertTrue(DemoScript.linesFor("anything").last().startsWith("done"))
    }

    @Test fun excludeAndNotes() {
        assertTrue(ExcludeList.isExcluded("com.example.Bank", "com.example.bank, com.x"))
        assertFalse(ExcludeList.isExcluded("com.other", "com.example.bank"))
        assertFalse(ExcludeList.isExcluded(null, "com.example.bank"))
        val notes = "com.example.mail = Sign with Sam\ncom.x = hi"
        assertEquals("Sign with Sam", AppNotes.noteFor("com.example.mail", notes))
        assertEquals(null, AppNotes.noteFor("com.other", notes))
    }

    @Test fun logFormatRedactsTyped() {
        assertEquals("[typed 5 chars]", SessionLogFormat.redactTyped("Type \"hello\""))
        assertEquals("Tap \"Send\"", SessionLogFormat.redactTyped("Tap \"Send\""))
        val e = SessionEvent(123L, "dispatch", "Tap \"Send\"", 42)
        assertTrue(e.toJsonLine().contains("\"latency_ms\":42"))
        assertTrue(SessionLogFormat.replayTable(listOf(e)).contains("dispatch"))
    }

    @Test fun cursorLogic() {
        assertEquals(0, CursorLogic.interpolate(0, 100, 0f))
        assertEquals(100, CursorLogic.interpolate(0, 100, 1f))
        assertEquals(50, CursorLogic.interpolate(0, 100, 0.5f))
        assertEquals(13, CursorLogic.trailPoints(0, 0, 100, 50).size)
        assertEquals(CursorPhase.CLICK, CursorLogic.phaseFor("Tap \"Send\"", true))
        assertEquals(CursorPhase.POINT, CursorLogic.phaseFor("Tap \"Send\"", false))
        assertEquals(CursorPhase.SWIPE, CursorLogic.phaseFor("Scroll down", true))
        assertEquals(CursorPhase.TYPING, CursorLogic.phaseFor("[typed 3 chars]", true))
        assertFalse(CursorState().visible)
        assertTrue(CursorState(10, 10, CursorPhase.CLICK).visible)
    }

    @Test fun lifecycleLogic() {
        assertTrue(com.nabin.stardive.shared.LifecycleLogic
            .shouldRestartAfterTaskRemoved(true, false))
        assertTrue(com.nabin.stardive.shared.LifecycleLogic
            .shouldRestartAfterTaskRemoved(false, true))
        assertFalse(com.nabin.stardive.shared.LifecycleLogic
            .shouldRestartAfterTaskRemoved(false, false))
        assertTrue(com.nabin.stardive.shared.LifecycleLogic
            .exitReasonLabel(11).contains("user stopped"))
        assertTrue(com.nabin.stardive.shared.LifecycleLogic
            .assistantStatusLabel(true, true).contains("default assistant"))
    }

    @Test fun screenChange() {
        assertTrue(ScreenChange.changed(null, "a"))
        assertFalse(ScreenChange.changed(ScreenChange.hash("a"), "a"))
        assertTrue(ScreenChange.changed(ScreenChange.hash("a"), "b"))
    }
}
