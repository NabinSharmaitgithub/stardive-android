package com.nabin.stardive.shared

/**
 * Pure logic for the v1.3.7 overlay additions taken from the
 * Bhavishya AI reference videos:
 *
 * 1. An animated rainbow border/glow around the inside perimeter of
 *    the screen while the agent is active (listening, thinking,
 *    working, paused on a countdown) — never when idle.
 * 2. A subtitle bubble above the floating character showing the
 *    user's live transcript while listening and the agent's
 *    narration/status while it works.
 *
 * Kept Android-free so the state -> visibility/text/geometry rules
 * are unit-testable.
 */
object RainbowBorderLogic {

    /**
     * Saturated full-spectrum hues seen around the reference border,
     * in perimeter order. The first colour repeats at the end so the
     * sweep gradient wraps seamlessly while it rotates.
     */
    val COLORS: IntArray = intArrayOf(
        0xFF00E5FF.toInt(), // cyan
        0xFF2979FF.toInt(), // blue
        0xFF7C4DFF.toInt(), // violet
        0xFFD500F9.toInt(), // magenta
        0xFFFF2E88.toInt(), // hot pink
        0xFFFF8A3D.toInt(), // peach / orange
        0xFFFFD600.toInt(), // yellow / gold
        0xFF00E676.toInt(), // green
        0xFF00E5FF.toInt()  // cyan again (seamless wrap)
    )

    /** One full trip of the colours around the screen edge. */
    const val ROTATION_PERIOD_MS: Long = 6_000L

    /**
     * The border is the "agent is on" signal. A Talk session keeps
     * [AgentUiState.listening] true for its whole life (including
     * transcription and while a command runs), a typed/brain command
     * sets [AgentUiState.running], and a risky-action pause sets
     * [AgentUiState.countdown]. Idle, Done and finished-Error states
     * have all three off, so the border hides there — including the
     * Done beat of the floating-window test, where the session flag
     * is still on but nothing is listening or running any more.
     */
    fun isVisible(state: AgentUiState): Boolean =
        !state.agentOverlaySuppressed &&
            !state.overlaysHiddenForScreenshot &&
            (state.listening || state.running || state.countdown > 0)

    /** Gradient rotation for a moment in time, 0..360 degrees. */
    fun rotationDegrees(elapsedMs: Long): Float {
        val phase = ((elapsedMs % ROTATION_PERIOD_MS) + ROTATION_PERIOD_MS) %
            ROTATION_PERIOD_MS
        return phase.toFloat() / ROTATION_PERIOD_MS.toFloat() * 360f
    }
}

object SubtitleLogic {

    /**
     * Caption text for the bubble above the character, reusing the
     * exact text the app already shows/speaks — no new narration:
     *
     * - countdown pause: what is about to happen, like the pill;
     * - working/thinking: the agent's narration/status ([doing]);
     * - listening: the user's live transcript ([heard]);
     * - otherwise (idle, done, error, nothing heard yet): empty,
     *   and the bubble hides.
     */
    fun textFor(state: AgentUiState): String {
        if (state.agentOverlaySuppressed ||
            state.overlaysHiddenForScreenshot) return ""
        val raw = when {
            state.countdown > 0 ->
                "${state.countdownLabel} in ${state.countdown}s"
            // While the model thinks, keep the command itself on
            // screen so it is obvious what is being worked on.
            state.running && state.doing.startsWith("Thinking") &&
                state.heard.isNotBlank() ->
                "\u201c${state.heard}\u201d — ${state.doing}"
            state.running && state.doing.isNotBlank() -> state.doing
            state.listening && state.heard.isNotBlank() -> state.heard
            state.running && state.status.isNotBlank() -> state.status
            else -> ""
        }
        return raw.trim().replace(Regex("\\s+"), " ")
    }

    /** Bubble left edge: centred on the character, clamped on-screen. */
    fun bubbleLeft(anchorX: Int, bubbleWidth: Int, screenWidth: Int, margin: Int): Int {
        val maxLeft = (screenWidth - margin - bubbleWidth).coerceAtLeast(margin)
        return (anchorX - bubbleWidth / 2).coerceIn(margin, maxLeft)
    }

    data class Placement(val top: Int, val flippedBelow: Boolean)

    /**
     * Bubble top edge: above the character by default (tail pointing
     * down at it); flips below when there is not enough room above,
     * and is clamped so the bubble is never cut off at either edge.
     */
    fun bubbleTop(
        anchorY: Int,
        bubbleHeight: Int,
        screenHeight: Int,
        margin: Int,
        gap: Int,
        characterHalfHeight: Int
    ): Placement {
        val aboveTop = anchorY - characterHalfHeight - gap - bubbleHeight
        if (aboveTop >= margin) return Placement(aboveTop, flippedBelow = false)
        val belowTop = anchorY + characterHalfHeight + gap
        val maxTop = (screenHeight - margin - bubbleHeight).coerceAtLeast(margin)
        return Placement(belowTop.coerceIn(margin, maxTop), flippedBelow = true)
    }

    /** Tail x inside the bubble: points at the character, kept off the corners. */
    fun tailCenterX(anchorX: Int, bubbleLeft: Int, bubbleWidth: Int, cornerInset: Int): Int {
        val maxX = (bubbleWidth - cornerInset).coerceAtLeast(cornerInset)
        return (anchorX - bubbleLeft).coerceIn(cornerInset, maxX)
    }
}
