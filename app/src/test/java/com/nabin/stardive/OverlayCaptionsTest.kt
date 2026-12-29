package com.nabin.stardive

import com.nabin.stardive.shared.AgentUiState
import com.nabin.stardive.shared.RainbowBorderLogic
import com.nabin.stardive.shared.SubtitleLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** v1.3.7 rainbow screen border + subtitle bubble logic. */
class OverlayCaptionsTest {

    // ---- Rainbow border visibility ----

    @Test fun borderHiddenWhenIdleDoneOrError() {
        assertFalse(RainbowBorderLogic.isVisible(AgentUiState()))
        assertFalse(RainbowBorderLogic.isVisible(
            AgentUiState(status = "Done: opened Spotify")))
        assertFalse(RainbowBorderLogic.isVisible(
            AgentUiState(lastError = "Provider busy", status = "Provider busy")))
        // Floating-window test Done beat: session flag still on,
        // but nothing listening/running — border must hide.
        assertFalse(RainbowBorderLogic.isVisible(
            AgentUiState(sessionActive = true, status = "Done: test")))
    }

    @Test fun borderShownWhileAgentActive() {
        assertTrue(RainbowBorderLogic.isVisible(
            AgentUiState(listening = true, sessionActive = true)))
        assertTrue(RainbowBorderLogic.isVisible(
            AgentUiState(listening = true, heard = "open Spotify")))
        assertTrue(RainbowBorderLogic.isVisible(
            AgentUiState(running = true, doing = "Thinking…")))
        assertTrue(RainbowBorderLogic.isVisible(
            AgentUiState(running = true, doing = "Opening Spotify")))
        assertTrue(RainbowBorderLogic.isVisible(
            AgentUiState(running = true, countdown = 2,
                countdownLabel = "Send message")))
        assertTrue(RainbowBorderLogic.isVisible(AgentUiState(countdown = 1)))
    }

    @Test fun borderColoursWrapAndRotate() {
        val colors = RainbowBorderLogic.COLORS
        assertEquals(colors.first(), colors.last())
        assertTrue(colors.size >= 8)
        assertEquals(0f, RainbowBorderLogic.rotationDegrees(0L), 0.01f)
        assertEquals(180f,
            RainbowBorderLogic.rotationDegrees(
                RainbowBorderLogic.ROTATION_PERIOD_MS / 2), 0.01f)
        assertEquals(0f,
            RainbowBorderLogic.rotationDegrees(
                RainbowBorderLogic.ROTATION_PERIOD_MS), 0.01f)
        val mid = RainbowBorderLogic.rotationDegrees(1_500L)
        assertTrue(mid > 0f && mid < 360f)
    }

    // ---- Subtitle text ----

    @Test fun subtitleShowsTranscriptWhileListening() {
        assertEquals("open Spotify and make a playlist",
            SubtitleLogic.textFor(AgentUiState(
                listening = true, sessionActive = true,
                heard = "  open Spotify   and make a playlist ")))
    }

    @Test fun subtitleShowsNarrationWhileWorking() {
        // Narration wins over the stale transcript while running.
        assertEquals("Opening Spotify and creating your playlist",
            SubtitleLogic.textFor(AgentUiState(
                listening = true, running = true,
                heard = "open Spotify",
                doing = "Opening Spotify and creating your playlist")))
        assertEquals("Thinking…",
            SubtitleLogic.textFor(AgentUiState(
                running = true, doing = "Thinking…")))
    }

    @Test fun subtitleShowsCountdownAndHidesWhenIdle() {
        assertEquals("Send message in 2s",
            SubtitleLogic.textFor(AgentUiState(
                running = true, countdown = 2, countdownLabel = "Send message")))
        assertEquals("", SubtitleLogic.textFor(AgentUiState()))
        assertEquals("", SubtitleLogic.textFor(
            AgentUiState(listening = true, sessionActive = true)))
        assertEquals("", SubtitleLogic.textFor(
            AgentUiState(status = "Done: opened Spotify", heard = "open Spotify")))
        assertEquals("", SubtitleLogic.textFor(
            AgentUiState(lastError = "Provider busy", doing = "Provider busy")))
    }

    // ---- Subtitle placement ----

    @Test fun bubbleClampsHorizontally() {
        // Centred normally.
        assertEquals(350, SubtitleLogic.bubbleLeft(500, 300, 1000, 12))
        // Character at the left edge: bubble stays on-screen.
        assertEquals(12, SubtitleLogic.bubbleLeft(20, 300, 1000, 12))
        // Character at the right edge.
        assertEquals(688, SubtitleLogic.bubbleLeft(980, 300, 1000, 12))
    }

    @Test fun bubbleSitsAboveAndFlipsNearTop() {
        val above = SubtitleLogic.bubbleTop(
            anchorY = 1000, bubbleHeight = 120, screenHeight = 2000,
            margin = 12, gap = 10, characterHalfHeight = 40)
        assertEquals(830, above.top)
        assertFalse(above.flippedBelow)

        val flipped = SubtitleLogic.bubbleTop(
            anchorY = 120, bubbleHeight = 120, screenHeight = 2000,
            margin = 12, gap = 10, characterHalfHeight = 40)
        assertEquals(170, flipped.top)
        assertTrue(flipped.flippedBelow)

        // Never cut off at the bottom either.
        val clamped = SubtitleLogic.bubbleTop(
            anchorY = 60, bubbleHeight = 120, screenHeight = 300,
            margin = 12, gap = 10, characterHalfHeight = 40)
        assertTrue(clamped.top + 120 <= 300 - 12)
    }

    @Test fun tailPointsAtCharacterWithinBubble() {
        assertEquals(150, SubtitleLogic.tailCenterX(500, 350, 300, 28))
        assertEquals(28, SubtitleLogic.tailCenterX(20, 12, 300, 28))
        assertEquals(272, SubtitleLogic.tailCenterX(980, 688, 300, 28))
    }
}
