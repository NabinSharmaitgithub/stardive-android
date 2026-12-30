package com.nabin.stardive.shared

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

data class AgentUiState(
    val running: Boolean = false,
    val listening: Boolean = false,
    /** A continuous Talk session is active (listening across commands). */
    val sessionActive: Boolean = false,
    /** Engine in use this session: "Soniox Realtime" / "Android Speech". */
    val voiceEngine: String = "",
    val heard: String = "",
    val doing: String = "",
    val status: String = "Idle — tap Talk and say what to do.",
    val countdown: Int = 0,
    val countdownLabel: String = "",
    val lastError: String = "",
    /** Mic level 0..1 for the level bar, like the original. */
    val level: Float = 0f,
    /** Commands heard this session, shown as bubbles like the original. */
    val utterances: List<String> = emptyList(),
    /** Companion highlight target (screen px), Freefall-style. */
    val highlight: HighlightRect? = null,
    val modeLabel: String = "",
    val cursor: CursorState = CursorState(),
    val overlayVisible: Boolean = false,
    /**
     * Briefly true while the accessibility screenshot for the model
     * is captured: border/cursor/subtitle/highlight hide so they do
     * not appear in it (they are no longer FLAG_SECURE — see
     * OverlayWindowLogic). The pill stays visible throughout.
     */
    val overlaysHiddenForScreenshot: Boolean = false,
    /**
     * Set by the 30s inactivity watchdog when it cancels a command:
     * border/cursor/subtitle stay removed (pill keeps the plain
     * message) until the next command starts, even though listening
     * is restored in a Talk session.
     */
    val agentOverlaySuppressed: Boolean = false
)

data class HighlightRect(val left: Int, val top: Int, val right: Int, val bottom: Int, val label: String)

/** Single source of truth shared by the app UI and the floating pill. */
object AgentState {
    private val _state = MutableStateFlow(AgentUiState())
    val state: StateFlow<AgentUiState> = _state.asStateFlow()

    /** Set by the pill / UI Cancel button during a risky-action countdown. */
    @Volatile var countdownCancelled: Boolean = false

    fun update(transform: (AgentUiState) -> AgentUiState) = _state.update(transform)
    fun reset() {
        countdownCancelled = false
        _state.value = AgentUiState(status = _state.value.status)
    }
}

data class DiagnosticEntry(val time: String, val message: String, val isError: Boolean)

/** Recent action/tap log (original keeps the last 20 taps; we keep 50). */
object DiagnosticsLog {
    private val _entries = MutableStateFlow<List<DiagnosticEntry>>(emptyList())
    val entries: StateFlow<List<DiagnosticEntry>> = _entries.asStateFlow()

    private val _lastError = MutableStateFlow("")
    val lastError: StateFlow<String> = _lastError.asStateFlow()

    private val timeFormat = SimpleDateFormat("HH:mm:ss", Locale.US)

    /**
     * [message] is diagnostics detail (may contain raw provider
     * payloads, keys redacted) and is shown only in Settings →
     * Diagnostics. The main UI error line is set ONLY from an
     * explicit plain-language [userMessage] — never from [message].
     * (v1.3.7 bug: a raw NVIDIA 410 JSON was mirrored to the home
     * screen because every error log updated the UI.)
     */
    fun log(message: String, isError: Boolean = false,
            userMessage: String? = null) {
        val entry = DiagnosticEntry(timeFormat.format(Date()), SecretRedactor.redact(message), isError)
        _entries.update { (listOf(entry) + it).take(50) }
        if (isError) {
            _lastError.value = SecretRedactor.redact(message)
            if (userMessage != null) {
                val plain = ProviderFailover.sanitizeUserMessage(userMessage)
                AgentState.update { it.copy(lastError = plain) }
            }
        }
    }

    fun clear() {
        _entries.value = emptyList()
        _lastError.value = ""
        AgentState.update { it.copy(lastError = "") }
    }
}

/** Timed session log (Freefall six-clocks subset) with export/replay. */
object SessionLog {
    private val _events = MutableStateFlow<List<SessionEvent>>(emptyList())
    val events: StateFlow<List<SessionEvent>> = _events.asStateFlow()

    fun record(phase: String, message: String, latencyMs: Long? = null) {
        val e = SessionEvent(
            System.currentTimeMillis(), phase,
            SecretRedactor.redact(SessionLogFormat.redactTyped(message)), latencyMs
        )
        _events.update { (it + e).takeLast(500) }
    }

    fun clear() { _events.value = emptyList() }
    fun exportJsonl(): String = SessionLogFormat.exportJsonl(_events.value)
    fun replay(): String = SessionLogFormat.replayTable(_events.value)
}
