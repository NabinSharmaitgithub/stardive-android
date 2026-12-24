package com.nabin.stardive

import com.nabin.stardive.core.actionmodels.ActionParser
import com.nabin.stardive.core.actionmodels.AgentAction
import com.nabin.stardive.core.actionmodels.LocalCommands
import com.nabin.stardive.core.actionmodels.PromptBuilder
import com.nabin.stardive.core.actionmodels.RiskyDetector
import com.nabin.stardive.core.actionmodels.ScreenElement
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ActionLineTest {

    @Test
    fun parsesOriginalActionLines() {
        assertEquals(AgentAction.TapElement(12), ActionParser.parseLine("tap 12"))
        assertEquals(AgentAction.TapElement(12), ActionParser.parseLine("- tap #12"))
        assertEquals(AgentAction.TapPoint(376, 870), ActionParser.parseLine("tap_xy 376, 870"))
        assertEquals(AgentAction.TapPoint(376, 870), ActionParser.parseLine("tap_xy(376, 870)"))
        assertEquals(AgentAction.TypeText("hello world"), ActionParser.parseLine("type \"hello world\""))
        assertEquals(AgentAction.Enter, ActionParser.parseLine("enter"))
        assertEquals(AgentAction.Swipe("up"), ActionParser.parseLine("swipe up"))
        assertEquals(AgentAction.Home, ActionParser.parseLine("home"))
        assertEquals(AgentAction.OpenApp("Calculator"), ActionParser.parseLine("open \"Calculator\""))
        assertEquals(AgentAction.Wait(2000), ActionParser.parseLine("wait 2"))
        assertEquals(AgentAction.Wait(1000), ActionParser.parseLine("wait"))
        assertEquals(
            AgentAction.Confirm("send the message"),
            ActionParser.parseLine("confirm \"send the message\"")
        )
        assertEquals(AgentAction.Speak("25"), ActionParser.parseLine("say \"25\""))
        assertEquals(AgentAction.Done("25"), ActionParser.parseLine("done \"25\""))
        assertEquals(AgentAction.Done("Done"), ActionParser.parseLine("done"))
    }

    @Test
    fun ignoresProseAndBlankLines() {
        assertNull(ActionParser.parseLine(""))
        assertNull(ActionParser.parseLine("I will tap the button now"))
        assertNull(ActionParser.parseLine("The answer is 25"))
    }

    @Test
    fun parsesBlock() {
        val actions = ActionParser.parseBlock(
            "open \"Calculator\"\nwait 1\ntap 7\ndone \"opened\""
        )
        assertEquals(4, actions.size)
        assertTrue(actions.last() is AgentAction.Done)
    }

    @Test
    fun localCommandsNormaliseLikeOriginal() {
        assertTrue(LocalCommands.isStop(LocalCommands.match("Stop!")))
        assertTrue(LocalCommands.isStop(LocalCommands.match("please stop")))
        assertTrue(LocalCommands.isStop(LocalCommands.match("stop stop stop")))
        assertEquals(AgentAction.Home, LocalCommands.match("go home"))
        assertEquals(AgentAction.Scroll("down"), LocalCommands.match("scroll down"))
        assertEquals(AgentAction.Scroll("up"), LocalCommands.match("um scroll up now"))
        // Longer instructions containing a command go to the model.
        assertNull(LocalCommands.match("stop the timer"))
        assertNull(LocalCommands.match("scroll down and tap Save"))
        // v1.3.0 Freefall grammar: bare "open <app>" is instant,
        // longer instructions still go to the model.
        assertEquals(AgentAction.OpenApp("calculator"), LocalCommands.match("open Calculator"))
        assertNull(LocalCommands.match("open Calculator and calculate five times five"))
    }

    @Test
    fun riskyLabelsDetected() {
        assertTrue(RiskyDetector.isRiskyLabel("Send"))
        assertTrue(RiskyDetector.isRiskyLabel("Post"))
        assertTrue(RiskyDetector.isRiskyLabel("Pay now"))
        assertTrue(RiskyDetector.isRiskyLabel("Delete account"))
        assertTrue(RiskyDetector.isRiskyLabel("Place order"))
        assertFalse(RiskyDetector.isRiskyLabel("Sender name"))
        assertFalse(RiskyDetector.isRiskyLabel("Settings"))
        assertFalse(RiskyDetector.isRiskyLabel(null))
    }

    @Test
    fun draftGuard() {
        assertTrue(RiskyDetector.isDraftOnlyRequest("Open X and draft a post about cats"))
        assertTrue(RiskyDetector.isDraftOnlyRequest("Write a message saying hello"))
        assertFalse(RiskyDetector.isDraftOnlyRequest("Write a message saying hello and send it"))
        assertTrue(RiskyDetector.isSendOrPostLabel("Send"))
        assertTrue(RiskyDetector.isSendOrPostLabel("Post"))
        assertFalse(RiskyDetector.isSendOrPostLabel("Compose post"))
    }

    @Test
    fun elementFormatMatchesOriginalShape() {
        val element = ScreenElement(
            index = 3, label = "7", kind = "button", clickable = true, editable = false,
            centerX = 100, centerY = 200, left = 0, top = 0, right = 200, bottom = 400
        )
        assertEquals("3 Button \"7\" at 100,200", element.format())
    }

    @Test
    fun promptContainsGoalElementsAndHistory() {
        val element = ScreenElement(
            index = 1, label = "Search", kind = "input", clickable = true, editable = true,
            centerX = 50, centerY = 60, left = 0, top = 0, right = 100, bottom = 120
        )
        val prompt = PromptBuilder.userPrompt(
            goal = "Search for cats",
            packageName = "com.example",
            elements = listOf(element),
            history = listOf("Open Browser -> ok"),
            screenWidth = 1080,
            screenHeight = 2400
        )
        assertTrue(prompt.contains("Instruction: Search for cats"))
        assertTrue(prompt.contains("1 Input \"Search\" at 50,60"))
        assertTrue(prompt.contains("1080x2400"))
        assertTrue(PromptBuilder.systemPrompt().contains("confirm \"<what>\""))
        assertTrue(PromptBuilder.systemPrompt().contains("tap_xy"))
    }
}
