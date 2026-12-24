package com.nabin.stardive.core.speech

import com.nabin.stardive.shared.StardiveSettings

/** Callbacks both speech engines report through. */
interface SpeechListener {
    fun onPartial(text: String)
    fun onUtterance(text: String)
    fun onLevel(level: Float)
    /** Non-retryable failure; the session should end. */
    fun onFatal(message: String)
    /** Transient trouble worth showing on the pill. */
    fun onStatus(message: String)
}

/** Which speech engine a Talk session actually runs on. */
enum class VoiceEngine(val title: String) {
    SONIOX("Soniox Realtime"),
    // The Apple Speech equivalent on Android.
    ANDROID("Android Speech")
}

/**
 * Voice-input selection with the original's semantics: Automatic uses
 * Soniox when a key is available, otherwise Android Speech; an explicit
 * Soniox choice with no key is an error, not a silent fallback.
 */
object VoiceSelection {
    sealed interface Resolution {
        data class Engine(val engine: VoiceEngine) : Resolution
        data object MissingSonioxKey : Resolution
    }

    fun resolve(voiceChoice: String, hasSonioxKey: Boolean): Resolution = when (voiceChoice) {
        StardiveSettings.VOICE_SONIOX ->
            if (hasSonioxKey) Resolution.Engine(VoiceEngine.SONIOX)
            else Resolution.MissingSonioxKey
        StardiveSettings.VOICE_ANDROID -> Resolution.Engine(VoiceEngine.ANDROID)
        // Automatic (and anything unknown from an older build).
        else -> Resolution.Engine(
            if (hasSonioxKey) VoiceEngine.SONIOX else VoiceEngine.ANDROID
        )
    }

    /** Soniox language hint for a settings language tag: "en-US" -> "en". */
    fun languageHint(languageTag: String): String =
        languageTag.substringBefore('-').lowercase().ifBlank { "en" }
}

/** Restart/reconnect delays, shared by both engines. */
object SpeechBackoff {
    /** Waits before successive Soniox replacement streams (original's list). */
    private val SONIOX_RECONNECT_MS = longArrayOf(0, 250, 500, 1_000, 2_000, 5_000)

    fun sonioxReconnectDelayMs(failedAttempts: Int): Long =
        SONIOX_RECONNECT_MS[failedAttempts.coerceIn(0, SONIOX_RECONNECT_MS.lastIndex)]

    /**
     * Delay before restarting Android's SpeechRecognizer after a result or
     * a transient error. Grows with consecutive errors so a silent room or
     * a busy recognizer never turns into a busy loop; a heard utterance
     * resets the count.
     */
    fun androidRestartDelayMs(consecutiveErrors: Int): Long = when {
        consecutiveErrors <= 0 -> 250L
        consecutiveErrors == 1 -> 400L
        consecutiveErrors == 2 -> 800L
        consecutiveErrors == 3 -> 1_500L
        consecutiveErrors == 4 -> 2_500L
        else -> 5_000L
    }
}

/**
 * Pure state machine for one continuous Talk session: Talk starts it,
 * utterances run commands while listening continues (barge-in), "stop"
 * or the Stop button ends it, and nothing restarts after it ends.
 * TalkSession drives the real recognizers/agent from these decisions.
 */
class SpeechSessionLogic {
    enum class Phase { IDLE, LISTENING, ACTING }

    enum class UtteranceAction {
        /** Run this command (cancelling any loop already acting). */
        RUN_COMMAND,
        /** The user said stop: end the whole session. */
        END_SESSION,
        /** No session is active; ignore. */
        IGNORE
    }

    var phase: Phase = Phase.IDLE
        private set

    val isActive: Boolean get() = phase != Phase.IDLE

    /** Returns true when a new session started. */
    fun onTalk(): Boolean {
        if (isActive) return false
        phase = Phase.LISTENING
        return true
    }

    fun onUtterance(isStopCommand: Boolean): UtteranceAction {
        if (!isActive) return UtteranceAction.IGNORE
        return if (isStopCommand) {
            phase = Phase.IDLE
            UtteranceAction.END_SESSION
        } else {
            // Barge-in: a new command replaces whatever is acting, like
            // the original's "speak to change course".
            phase = Phase.ACTING
            UtteranceAction.RUN_COMMAND
        }
    }

    /** A local command (home/scroll/back) ran without the agent loop. */
    fun onLocalCommandDone() {
        if (phase == Phase.ACTING) phase = Phase.LISTENING
    }

    /**
     * The agent loop finished a command. Returns true when the session is
     * still active and listening should carry on for the next command.
     */
    fun onAgentFinished(): Boolean {
        if (!isActive) return false
        phase = Phase.LISTENING
        return true
    }

    /** Stop button / fatal error / permission loss: session over. */
    fun onStop() {
        phase = Phase.IDLE
    }

    /** Whether a recognizer may (re)start right now. */
    fun shouldListen(): Boolean = isActive
}
