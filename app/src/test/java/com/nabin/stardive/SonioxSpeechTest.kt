package com.nabin.stardive

import com.nabin.stardive.core.speech.SonioxKeyCheck
import com.nabin.stardive.core.speech.SonioxRequest
import com.nabin.stardive.core.speech.SonioxServerMessage
import com.nabin.stardive.core.speech.SonioxToken
import com.nabin.stardive.core.speech.SpeechBackoff
import com.nabin.stardive.core.speech.SpeechEvent
import com.nabin.stardive.core.speech.SpeechSessionLogic
import com.nabin.stardive.core.speech.UtteranceAssembler
import com.nabin.stardive.core.speech.VoiceEngine
import com.nabin.stardive.core.speech.VoiceSelection
import com.nabin.stardive.shared.StardiveSettings
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SonioxSpeechTest {

    // MARK: - Protocol messages

    @Test
    fun startRequestMatchesOriginal() {
        val start = SonioxRequest.start(languageHints = listOf("en"))
        assertTrue(start.contains("\"model\":\"stt-rt-v6\""))
        assertTrue(start.contains("\"audio_format\":\"pcm_s16le\""))
        assertTrue(start.contains("\"sample_rate\":16000"))
        assertTrue(start.contains("\"num_channels\":1"))
        assertTrue(start.contains("\"language_hints\":[\"en\"]"))
        assertTrue(start.contains("\"enable_endpoint_detection\":true"))
        assertTrue(start.contains("\"max_endpoint_delay_ms\":1500"))
        assertTrue(start.contains("\"endpoint_sensitivity\":0.3"))
        assertTrue(start.contains("\"endpoint_latency_adjustment_level\":2"))
        // No key material ever rides in the start request.
        assertFalse(start.contains("api_key"))
        assertEquals("wss://stt-rt.soniox.com/transcribe-websocket", SonioxRequest.URL)
        assertEquals("{\"type\":\"ping\",\"id\":3}", SonioxRequest.ping(3))
        assertEquals("{\"type\":\"finalize\"}", SonioxRequest.FINALIZE)
    }

    @Test
    fun parsesTranscriptPongAndErrors() {
        val transcript = SonioxServerMessage.parse(
            """{"tokens":[{"text":"Open","is_final":false},{"text":" the","is_final":true}],""" +
                """"final_audio_proc_ms":600,"total_audio_proc_ms":1200}"""
        ) as SonioxServerMessage.Transcript
        assertEquals(
            listOf(SonioxToken("Open", false), SonioxToken(" the", true)),
            transcript.tokens
        )
        assertEquals(600.0, transcript.finalAudioMs, 0.0)
        assertEquals(1200.0, transcript.totalAudioMs, 0.0)
        assertFalse(transcript.finished)

        assertEquals(
            SonioxServerMessage.Pong(7),
            SonioxServerMessage.parse("""{"type":"pong","id":7}""")
        )
        assertNull(SonioxServerMessage.parse("""{"type":"something-else"}"""))

        // Bad-key fixture shape from the original's tests.
        val badKey = SonioxServerMessage.parse(
            """{"tokens":[],"final_audio_proc_ms":0,"total_audio_proc_ms":0,""" +
                """"error_code":401,"error_type":"unauthenticated",""" +
                """"error_message":"Incorrect API key provided."}"""
        ) as SonioxServerMessage.ServiceError
        assertEquals(401, badKey.code)
        assertFalse(badKey.isRetryable)
        assertTrue(SonioxServerMessage.ServiceError(429, "slow down").isRetryable)
        assertTrue(SonioxServerMessage.ServiceError(500, "oops").isRetryable)
        assertFalse(SonioxServerMessage.ServiceError(402, "no balance").isRetryable)
    }

    @Test
    fun keyCheckMatchesOriginalSemantics() {
        assertTrue(
            SonioxKeyCheck.evaluate(200, """{"models":[{"id":"stt-rt-v6"}]}""").accepted
        )
        // An OpenRouter-shaped body is not a Soniox success.
        assertFalse(SonioxKeyCheck.evaluate(200, """{"data":{"label":"x"}}""").accepted)
        assertEquals(
            "Access denied. Check the key and its permissions.",
            SonioxKeyCheck.evaluate(401, "").message
        )
        assertEquals(
            "Too many requests. Try again later.",
            SonioxKeyCheck.evaluate(429, "").message
        )
        assertFalse(SonioxKeyCheck.evaluate(500, "").accepted)
    }

    // MARK: - Utterance assembly / splitting

    private fun token(text: String, final: Boolean = true) = SonioxToken(text, final)

    @Test
    fun splitsTwoUtterancesAtEndpointMarkers() {
        val assembler = UtteranceAssembler(fallbackDelayMs = 2000)
        var events = assembler.consume(
            listOf(token("Open", false), token(" Calculator", false)), nowMs = 0
        )
        assertEquals(listOf(SpeechEvent.Partial("Open Calculator")), events)

        events = assembler.consume(
            listOf(
                token("Open"), token(" Calculator"), token("<end>"),
                token("Scroll", false), token(" down", false)
            ),
            nowMs = 1000
        )
        assertEquals(
            listOf(
                SpeechEvent.Utterance("Open Calculator"),
                SpeechEvent.Partial("Scroll down")
            ),
            events
        )

        events = assembler.consume(
            listOf(token("Scroll"), token(" down"), token("<end>")), nowMs = 2000
        )
        assertEquals(listOf(SpeechEvent.Utterance("Scroll down")), events)
        assertEquals("", assembler.text)
    }

    @Test
    fun provisionalWordsAreReplacedNotAppended() {
        val assembler = UtteranceAssembler(fallbackDelayMs = null)
        assembler.consume(listOf(token("cal", false)), nowMs = 0)
        val events = assembler.consume(
            listOf(token("calculator", false)), nowMs = 100
        )
        assertEquals(listOf(SpeechEvent.Partial("calculator")), events)
        // Final words stick; later provisionals follow them.
        val next = assembler.consume(
            listOf(token("open"), token(" cal", false)), nowMs = 200
        )
        assertEquals(listOf(SpeechEvent.Partial("open cal")), next)
    }

    @Test
    fun fallbackEndpointFinalizesAndDropsRepeatedFinals() {
        val assembler = UtteranceAssembler(fallbackDelayMs = 2000)
        assembler.consume(listOf(token("go home", false)), nowMs = 0)
        assertNull(assembler.expireFallback(nowMs = 1999))
        assertEquals(
            SpeechEvent.Utterance("go home"),
            assembler.expireFallback(nowMs = 2000)
        )
        // Soniox answers finalize by re-sending the words as final + <fin>;
        // those must not become a second utterance.
        val events = assembler.consume(
            listOf(token("go"), token(" home"), token("<fin>")), nowMs = 2100
        )
        assertTrue(events.none { it is SpeechEvent.Utterance })
        // And the next real utterance still works.
        val next = assembler.consume(
            listOf(token("stop"), token("<end>")), nowMs = 3000
        )
        assertEquals(listOf(SpeechEvent.Utterance("stop")), next)
    }

    @Test
    fun punctuationOnlyUtteranceIsDropped() {
        val assembler = UtteranceAssembler(fallbackDelayMs = null)
        val events = assembler.consume(listOf(token("."), token("<end>")), nowMs = 0)
        assertTrue(events.none { it is SpeechEvent.Utterance })
    }

    @Test
    fun streamRestartRegrowsShownTextWithoutRepeating() {
        val assembler = UtteranceAssembler(fallbackDelayMs = 2000)
        assembler.consume(listOf(token("open"), token(" set", false)), nowMs = 0)
        assembler.streamRestarted(nowMs = 500)
        // New stream re-transcribes: partials that only regrow are held.
        assertTrue(
            assembler.consume(listOf(token(" set", false)), nowMs = 600)
                .none { it is SpeechEvent.Partial }
        )
        val events = assembler.consume(
            listOf(token(" settings", false)), nowMs = 700
        )
        assertEquals(listOf(SpeechEvent.Partial("open settings")), events)
    }

    // MARK: - Voice selection

    @Test
    fun automaticFallsBackToAndroidWithoutSonioxKey() {
        assertEquals(
            VoiceSelection.Resolution.Engine(VoiceEngine.ANDROID),
            VoiceSelection.resolve(StardiveSettings.VOICE_AUTOMATIC, hasSonioxKey = false)
        )
        assertEquals(
            VoiceSelection.Resolution.Engine(VoiceEngine.SONIOX),
            VoiceSelection.resolve(StardiveSettings.VOICE_AUTOMATIC, hasSonioxKey = true)
        )
        assertEquals(
            VoiceSelection.Resolution.MissingSonioxKey,
            VoiceSelection.resolve(StardiveSettings.VOICE_SONIOX, hasSonioxKey = false)
        )
        assertEquals(
            VoiceSelection.Resolution.Engine(VoiceEngine.SONIOX),
            VoiceSelection.resolve(StardiveSettings.VOICE_SONIOX, hasSonioxKey = true)
        )
        assertEquals(
            VoiceSelection.Resolution.Engine(VoiceEngine.ANDROID),
            VoiceSelection.resolve(StardiveSettings.VOICE_ANDROID, hasSonioxKey = true)
        )
        assertEquals("en", VoiceSelection.languageHint("en-US"))
        assertEquals("ne", VoiceSelection.languageHint("ne-NP"))
    }

    // MARK: - Continuous session transitions

    @Test
    fun sessionResumesListeningAfterEachCommand() {
        val logic = SpeechSessionLogic()
        assertFalse(logic.isActive)
        assertEquals(
            SpeechSessionLogic.UtteranceAction.IGNORE,
            logic.onUtterance(isStopCommand = false)
        )
        assertTrue(logic.onTalk())
        assertFalse(logic.onTalk()) // already active
        assertEquals(
            SpeechSessionLogic.UtteranceAction.RUN_COMMAND,
            logic.onUtterance(isStopCommand = false)
        )
        assertEquals(SpeechSessionLogic.Phase.ACTING, logic.phase)
        // Barge-in while acting replaces the command.
        assertEquals(
            SpeechSessionLogic.UtteranceAction.RUN_COMMAND,
            logic.onUtterance(isStopCommand = false)
        )
        assertTrue(logic.onAgentFinished()) // resume listening
        assertEquals(SpeechSessionLogic.Phase.LISTENING, logic.phase)
        assertTrue(logic.shouldListen())
    }

    @Test
    fun spokenStopAndStopButtonPreventRestart() {
        val logic = SpeechSessionLogic()
        logic.onTalk()
        logic.onUtterance(isStopCommand = false)
        assertEquals(
            SpeechSessionLogic.UtteranceAction.END_SESSION,
            logic.onUtterance(isStopCommand = true)
        )
        assertFalse(logic.isActive)
        assertFalse(logic.shouldListen())
        assertFalse(logic.onAgentFinished()) // no resume after stop

        logic.onTalk()
        logic.onStop()
        assertFalse(logic.shouldListen())
        assertEquals(
            SpeechSessionLogic.UtteranceAction.IGNORE,
            logic.onUtterance(isStopCommand = false)
        )
    }

    @Test
    fun restartBackoffGrowsAndCaps() {
        assertEquals(250L, SpeechBackoff.androidRestartDelayMs(0))
        assertTrue(
            SpeechBackoff.androidRestartDelayMs(3) >
                SpeechBackoff.androidRestartDelayMs(1)
        )
        assertEquals(5_000L, SpeechBackoff.androidRestartDelayMs(50))
        // Original's Soniox reconnect waits, last one repeats.
        assertEquals(0L, SpeechBackoff.sonioxReconnectDelayMs(0))
        assertEquals(250L, SpeechBackoff.sonioxReconnectDelayMs(1))
        assertEquals(5_000L, SpeechBackoff.sonioxReconnectDelayMs(99))
    }
}
