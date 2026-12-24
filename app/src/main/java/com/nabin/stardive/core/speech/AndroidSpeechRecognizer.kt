package com.nabin.stardive.core.speech

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import com.nabin.stardive.shared.DiagnosticsLog

/**
 * Continuous Android SpeechRecognizer — the Apple Speech equivalent.
 * Android's recognizer is one-utterance-per-start, so a session restarts
 * it after every result and transient error (no match, speech timeout,
 * recognizer busy) with growing backoff, until the user stops the
 * session. Live partials flow through so exact local commands can act
 * mid-sentence, same as the original.
 *
 * All recognizer calls happen on the main thread, as Android requires.
 */
class AndroidSpeechRecognizer(
    private val context: Context,
    private val languageTag: String,
    private val preferOffline: Boolean = false,
    private val listener: SpeechListener
) {
    private val mainHandler = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    @Volatile private var active = false
    private var consecutiveErrors = 0
    private var restartScheduled = false

    fun start() {
        if (!SpeechRecognizer.isRecognitionAvailable(context)) {
            listener.onFatal(
                "Speech recognition isn't available on this phone. " +
                    "Add a Soniox key or type a command instead."
            )
            return
        }
        active = true
        consecutiveErrors = 0
        mainHandler.post { startListening() }
    }

    fun stop() {
        active = false
        mainHandler.removeCallbacksAndMessages(null)
        mainHandler.post {
            recognizer?.runCatching { cancel() }
            recognizer?.runCatching { destroy() }
            recognizer = null
        }
        listener.onLevel(0f)
    }

    private fun startListening() {
        if (!active) return
        restartScheduled = false
        val speech = recognizer ?: SpeechRecognizer.createSpeechRecognizer(context)
            .also { created ->
                recognizer = created
                created.setRecognitionListener(recognitionListener)
            }
        val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(
                RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
            )
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, languageTag)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
            // "Voice stays on your phone" (Freefall local-STT equivalent):
            // ask Android for on-device recognition when available.
            if (preferOffline) {
                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
            }
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1500L)
            putExtra(
                RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS,
                1200L
            )
        }
        runCatching { speech.startListening(intent) }
            .onFailure { e ->
                DiagnosticsLog.log(
                    "Couldn't start listening: ${e.message}", isError = true
                )
                scheduleRestart(error = true)
            }
    }

    /** Restart after a result/error, unless the session has ended. */
    private fun scheduleRestart(error: Boolean) {
        if (!active || restartScheduled) return
        if (error) consecutiveErrors++ else consecutiveErrors = 0
        restartScheduled = true
        val delayMs = SpeechBackoff.androidRestartDelayMs(consecutiveErrors)
        mainHandler.postDelayed({ startListening() }, delayMs)
    }

    private fun recreateAndRestart() {
        recognizer?.runCatching { destroy() }
        recognizer = null
        scheduleRestart(error = true)
    }

    private val recognitionListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) {
            if (active) listener.onStatus("Listening… speak now")
        }

        override fun onBeginningOfSpeech() {}

        override fun onRmsChanged(rmsdB: Float) {
            // rmsdB roughly -2..10; normalise for the level bar.
            listener.onLevel(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
        }

        override fun onBufferReceived(buffer: ByteArray?) {}

        override fun onEndOfSpeech() {
            listener.onLevel(0f)
        }

        override fun onError(error: Int) {
            listener.onLevel(0f)
            if (!active) return
            when (error) {
                // Silence / nothing recognised: keep listening quietly.
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> scheduleRestart(error = true)
                // Previous instance still tearing down: recreate it.
                SpeechRecognizer.ERROR_RECOGNIZER_BUSY,
                SpeechRecognizer.ERROR_CLIENT -> recreateAndRestart()
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> {
                    active = false
                    listener.onFatal(
                        "Microphone permission is off — allow it in the setup checklist."
                    )
                }
                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> {
                    listener.onStatus("Speech service network error — retrying…")
                    DiagnosticsLog.log("Android speech network error", isError = true)
                    scheduleRestart(error = true)
                }
                else -> {
                    DiagnosticsLog.log("Android speech error ($error)", isError = true)
                    scheduleRestart(error = true)
                }
            }
        }

        override fun onResults(results: Bundle?) {
            listener.onLevel(0f)
            if (!active) return
            val text = results
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()?.trim().orEmpty()
            // Resume listening first so the next command can be spoken
            // while this one acts (barge-in); TalkSession decides what
            // the utterance does.
            scheduleRestart(error = false)
            if (text.isNotBlank()) listener.onUtterance(text)
        }

        override fun onPartialResults(partialResults: Bundle?) {
            if (!active) return
            val text = partialResults
                ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()?.trim().orEmpty()
            if (text.isNotBlank()) listener.onPartial(text)
        }

        override fun onEvent(eventType: Int, params: Bundle?) {}
    }
}
