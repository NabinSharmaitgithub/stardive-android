package com.nabin.stardive.core.speech

/** Speech events, mirroring the original's SpeechEvent. */
sealed interface SpeechEvent {
    /** The text of the utterance in progress changed. */
    data class Partial(val text: String) : SpeechEvent

    /** One complete utterance, trimmed and never empty. */
    data class Utterance(val text: String) : SpeechEvent
}

/**
 * Turns Soniox's token stream into speech events: a partial whenever the
 * text of the utterance in progress changes, and one utterance per
 * endpoint. Direct port of the original's UtteranceAssembler; time is
 * passed in (millis) so tests drive the fallback with their own instants.
 *
 * The utterance in progress is its final tokens followed by the latest
 * non-final ones. It ends at Soniox's `<end>` or `<fin>` marker, or
 * locally when its text has not changed for the fallback delay.
 */
class UtteranceAssembler(private val fallbackDelayMs: Long?) {

    private var finalText = ""
    private var provisionalText = ""
    /** The last partial emitted, or "" once its utterance has ended. */
    private var shownText = ""
    private var lastChangeMs: Long? = null
    /**
     * After a local endpoint: tokens up to the `<fin>` answering its
     * finalize request repeat the utterance already emitted.
     */
    private var discardingUntilFinalized = false
    /**
     * After a stream restart: the new stream re-transcribes audio whose
     * words are already shown, so partials that only regrow the shown
     * text are held back.
     */
    private var regrowing = false
    /**
     * After a stream restart that kept final words: Soniox begins each
     * stream's text without a leading space, so the new stream's first
     * word needs one to stay apart from those words.
     */
    private var separateNextWord = false

    /** The text of the utterance in progress, trimmed. */
    val text: String get() = trimmed(finalText + provisionalText)

    /** When the fallback will end the utterance in progress, if it has text. */
    val fallbackDeadlineMs: Long?
        get() {
            val delay = fallbackDelayMs ?: return null
            val lastChange = lastChangeMs ?: return null
            if (text.isEmpty()) return null
            return lastChange + delay
        }

    /** Applies the tokens of one response received at [nowMs]. */
    fun consume(tokens: List<SonioxToken>, nowMs: Long): List<SpeechEvent> {
        val events = mutableListOf<SpeechEvent>()
        val before = text
        provisionalText = ""
        for (token in tokens) {
            if (discardingUntilFinalized) {
                if (token.isFinal && token.text == SonioxToken.FINALIZE_MARKER) {
                    discardingUntilFinalized = false
                }
                continue
            }
            when {
                token.isMarker -> {
                    if (token.isFinal) endUtterance()?.let { events += it }
                }
                token.isFinal -> {
                    finalText += separated(token.text)
                    if (token.text.isNotEmpty()) separateNextWord = false
                }
                else -> {
                    provisionalText += if (provisionalText.isEmpty()) {
                        separated(token.text)
                    } else {
                        token.text
                    }
                }
            }
        }
        val current = text
        // A new utterance that began in this response starts its own clock.
        if (current != before || lastChangeMs == null) lastChangeMs = nowMs
        if (current != shownText && !(regrowing && shownText.startsWith(current))) {
            regrowing = false
            shownText = current
            events += SpeechEvent.Partial(current)
        }
        return events
    }

    /**
     * Ends the utterance in progress if its text has not changed since
     * `nowMs - fallbackDelay`. The caller sends Soniox a finalize request
     * with it; Soniox then re-sends this utterance's words as final tokens
     * up to a `<fin>` marker, and those are dropped.
     */
    fun expireFallback(nowMs: Long): SpeechEvent.Utterance? {
        val deadline = fallbackDeadlineMs ?: return null
        if (nowMs < deadline) return null
        discardingUntilFinalized = true
        return endUtterance(includingProvisional = true)
    }

    /**
     * A replacement stream started at [nowMs]. It is sent the previous
     * stream's unconfirmed audio, which produced the tentative words, so
     * they are forgotten and transcribed afresh. The fallback delay
     * restarts, giving the new stream time to catch up.
     */
    fun streamRestarted(nowMs: Long) {
        provisionalText = ""
        discardingUntilFinalized = false
        regrowing = true
        separateNextWord = finalText.lastOrNull()?.let { !it.isWhitespace() } ?: false
        lastChangeMs = nowMs
    }

    /** Ends the session: whatever text is pending becomes the last utterance. */
    fun finish(): SpeechEvent.Utterance? = endUtterance(includingProvisional = true)

    private fun endUtterance(includingProvisional: Boolean = false): SpeechEvent.Utterance? {
        val utterance = trimmed(
            if (includingProvisional) finalText + provisionalText else finalText
        )
        finalText = ""
        provisionalText = ""
        shownText = ""
        regrowing = false
        separateNextWord = false
        lastChangeMs = null
        // A stray "." or "?" is not something the user said.
        if (utterance.none { it.isLetterOrDigit() }) return null
        return SpeechEvent.Utterance(utterance)
    }

    /**
     * [text] with a space in front when it begins the first word of a
     * replacement stream that continues final words. Punctuation and text
     * that already starts with a space are left alone.
     */
    private fun separated(text: String): String {
        val first = text.firstOrNull() ?: return text
        return if (separateNextWord && first.isLetterOrDigit()) " $text" else text
    }

    private fun trimmed(text: String): String = text.trim()
}
