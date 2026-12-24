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
    val utterances: List<String> = emptyList()
)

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

    fun log(message: String, isError: Boolean = false) {
        val entry = DiagnosticEntry(timeFormat.format(Date()), message, isError)
        _entries.update { (listOf(entry) + it).take(50) }
        if (isError) {
            _lastError.value = message
            AgentState.update { it.copy(lastError = message) }
        }
    }

    fun clear() {
        _entries.value = emptyList()
        _lastError.value = ""
        AgentState.update { it.copy(lastError = "") }
    }
}
