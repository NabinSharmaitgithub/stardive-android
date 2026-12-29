package com.nabin.stardive.core.speech

import android.content.Context
import com.nabin.stardive.core.actionmodels.LocalCommands
import com.nabin.stardive.core.auth.AuthController
import com.nabin.stardive.core.agentloop.AgentController
import com.nabin.stardive.shared.AgentState
import com.nabin.stardive.shared.DiagnosticsLog
import com.nabin.stardive.shared.SettingsStore
import com.nabin.stardive.widgets.OverlayService
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * One continuous Talk session, like the original's SessionController:
 * tap Talk once and Stardive keeps listening across commands — listen,
 * act, listen again — until you say "stop" or tap Stop on the pill or
 * main screen. Speaking a new command while the agent is acting
 * interrupts it and takes over ("speak to change course"); exact local
 * commands (stop/home/scroll/back/recents) act instantly, even
 * mid-sentence, with no model call.
 *
 * Voice engine follows the original's VoiceChoice: Automatic uses
 * Soniox Realtime when a Soniox key is saved, otherwise Android Speech
 * (the Apple Speech equivalent). Stop the session to switch engines.
 */
object TalkSession {
    private val logic = SpeechSessionLogic()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var appContext: Context? = null
    private var soniox: SonioxRecognizer? = null
    private var androidSpeech: AndroidSpeechRecognizer? = null
    private var commandGeneration = 0
    /** Local command already fired from a partial; its final is a repeat. */
    private var firedPartialCommand: String? = null
    private var stopping = false
    private var sonioxFellBack = false
    private var wakeLock: android.os.PowerManager.WakeLock? = null
    private var audioFocusRequest: android.media.AudioFocusRequest? = null

    val isActive: Boolean get() = logic.isActive

    fun start(context: Context) {
        if (logic.isActive) return
        // Required login: enforced here, not just by hiding Talk.
        AuthController.blockedMessage()?.let { message ->
            AgentState.update {
                it.copy(lastError = message, status = message, doing = message)
            }
            DiagnosticsLog.log(message, isError = true)
            return
        }
        val ctx = context.applicationContext
        appContext = ctx
        val store = SettingsStore(ctx)
        val settings = store.load()

        val engine = when (
            val resolution = VoiceSelection.resolve(
                settings.voiceChoice,
                hasSonioxKey = store.hasSonioxKey()
            )
        ) {
            is VoiceSelection.Resolution.Engine -> resolution.engine
            VoiceSelection.Resolution.MissingSonioxKey -> {
                val message = "No Soniox key yet — add one in Settings → API Keys → " +
                    "Soniox, or choose Automatic / Android Speech."
                AgentState.update {
                    it.copy(lastError = message, status = message, doing = message)
                }
                DiagnosticsLog.log(message, isError = true)
                return
            }
        }

        if (!logic.onTalk()) return
        stopping = false
        sonioxFellBack = false
        firedPartialCommand = null
        AgentController.sessionStopHook = { stopSession("Stopped") }
        AgentState.update {
            it.copy(
                sessionActive = true,
                listening = true,
                voiceEngine = engine.title,
                heard = "",
                doing = "",
                lastError = "",
                status = "Listening… speak now"
            )
        }
        DiagnosticsLog.log("Talk session started (${engine.title})")
        acquireWakeLock(ctx)
        requestAudioFocus(ctx)

        // Foreground service (microphone type) + floating pill, so the
        // session survives leaving the app.
        OverlayService.start(ctx)

        when (engine) {
            VoiceEngine.SONIOX -> {
                val key = store.sonioxKey()
                if (key.isNullOrBlank()) {
                    stopSession("Couldn't read the Soniox key. Reopen Settings and try again.")
                    return
                }
                soniox = SonioxRecognizer(
                    apiKey = key,
                    languageHints = listOf(
                        VoiceSelection.languageHint(settings.voiceLanguage)
                    ),
                    listener = speechListener
                ).also { it.start() }
            }
            VoiceEngine.ANDROID -> {
                androidSpeech = AndroidSpeechRecognizer(
                    context = ctx,
                    languageTag = settings.voiceLanguage,
                    preferOffline = settings.preferOfflineVoice,
                    listener = speechListener
                ).also { it.start() }
            }
        }
    }

    /** Stop button, spoken "stop", fatal error: end the whole session. */
    fun stopSession(reason: String = "Stopped") {
        if (stopping) return
        if (!logic.isActive && soniox == null && androidSpeech == null) return
        stopping = true
        releaseWakeLock()
        abandonAudioFocus()
        logic.onStop()
        AgentController.sessionStopHook = null
        soniox?.stop()
        soniox = null
        androidSpeech?.stop()
        androidSpeech = null
        firedPartialCommand = null
        val ctx = appContext
        if (ctx != null) AgentController.stop(ctx, reason)
        AgentState.update {
            it.copy(
                sessionActive = false,
                listening = false,
                running = false,
                level = 0f,
                voiceEngine = "",
                countdown = 0,
                status = reason,
                doing = reason
            )
        }
        DiagnosticsLog.log("Talk session ended: $reason")
        stopping = false
        if (ctx != null) {
            scope.launch {
                delay(2500)
                if (!logic.isActive) OverlayService.stop(ctx)
            }
        }
    }

    private fun runCommand(text: String) {
        val ctx = appContext ?: return
        val generation = ++commandGeneration
        AgentState.update {
            it.copy(listening = true, status = "Working on: $text")
        }
        AgentController.run(ctx, text) {
            // Only the latest command's finish resumes listening; a
            // barge-in command supersedes the cancelled one.
            if (generation == commandGeneration && logic.onAgentFinished()) {
                AgentState.update {
                    it.copy(
                        listening = true,
                        heard = "",
                        status = "Listening… speak now"
                    )
                }
            }
        }
    }

    private val speechListener: SpeechListener = object : SpeechListener {
        override fun onPartial(text: String) {
            if (!logic.isActive) return
            AgentState.update { it.copy(heard = text, listening = true) }
            // Early start: an exact local command acts immediately,
            // before the sentence finishes.
            val local = LocalCommands.match(text)
            if (local == null) {
                if (firedPartialCommand != null && firedPartialCommand != text) {
                    firedPartialCommand = null
                }
                return
            }
            if (firedPartialCommand == text) return
            firedPartialCommand = text
            if (LocalCommands.isStop(local)) {
                stopSession("Stopped")
            } else if (logic.onUtterance(isStopCommand = false) ==
                SpeechSessionLogic.UtteranceAction.RUN_COMMAND
            ) {
                runCommand(text)
            }
        }

        override fun onUtterance(text: String) {
            if (!logic.isActive) return
            if (firedPartialCommand == text) {
                // Already acted on this from the partial; don't repeat it.
                firedPartialCommand = null
                return
            }
            firedPartialCommand = null
            val isStop = LocalCommands.isStop(LocalCommands.match(text))
            when (logic.onUtterance(isStop)) {
                SpeechSessionLogic.UtteranceAction.END_SESSION ->
                    stopSession("Stopped")
                SpeechSessionLogic.UtteranceAction.RUN_COMMAND ->
                    runCommand(text)
                SpeechSessionLogic.UtteranceAction.IGNORE -> Unit
            }
        }

        override fun onLevel(level: Float) {
            if (logic.isActive) AgentState.update { it.copy(level = level) }
        }

        override fun onFatal(rawMessage: String) {
            val message = com.nabin.stardive.shared.ProviderFailover
                .sanitizeUserMessage(rawMessage)
            // Soniox failure: fall back to Android Speech once instead
            // of ending the session with a raw error.
            val ctx = appContext
            if (soniox != null && !sonioxFellBack && ctx != null &&
                logic.isActive) {
                sonioxFellBack = true
                soniox?.stop(); soniox = null
                DiagnosticsLog.log("Soniox failed, using Android Speech: $message",
                    isError = true)
                AgentState.update {
                    it.copy(voiceEngine = VoiceEngine.ANDROID.title,
                        status = message, listening = true)
                }
                val settings = SettingsStore(ctx).load()
                androidSpeech = AndroidSpeechRecognizer(
                    context = ctx, languageTag = settings.voiceLanguage,
                    preferOffline = settings.preferOfflineVoice,
                    listener = speechListener).also { it.start() }
                return
            }
            AgentState.update { it.copy(lastError = message) }
            DiagnosticsLog.log(message, isError = true)
            stopSession(message)
            // Keep the error visible after the generic stop update.
            AgentState.update { it.copy(lastError = message, status = message) }
        }

        override fun onStatus(message: String) {
            if (!logic.isActive) return
            AgentState.update {
                if (it.running) it else it.copy(status = message, listening = true)
            }
        }
    }

    private fun acquireWakeLock(ctx: Context) {
        runCatching {
            val pm = ctx.getSystemService(Context.POWER_SERVICE)
                as android.os.PowerManager
            wakeLock = pm.newWakeLock(
                android.os.PowerManager.PARTIAL_WAKE_LOCK, "stardive:talk"
            ).apply { setReferenceCounted(false); acquire(30 * 60 * 1000L) }
            DiagnosticsLog.log("Wake lock acquired for Talk session")
        }.onFailure {
            DiagnosticsLog.log("Wake lock failed: ${it.message}", isError = true)
        }
    }

    private fun releaseWakeLock() {
        runCatching { if (wakeLock?.isHeld == true) wakeLock?.release() }
        wakeLock = null
    }

    private fun requestAudioFocus(ctx: Context) {
        runCatching {
            val audio = ctx.getSystemService(Context.AUDIO_SERVICE)
                as android.media.AudioManager
            val attrs = android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_ASSISTANT)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                .build()
            audioFocusRequest = android.media.AudioFocusRequest.Builder(
                android.media.AudioManager.AUDIOFOCUS_GAIN_TRANSIENT_MAY_DUCK
            ).setAudioAttributes(attrs)
                .setOnAudioFocusChangeListener { change ->
                    DiagnosticsLog.log("Audio focus change: $change")
                }.build()
            audio.requestAudioFocus(audioFocusRequest!!)
        }
    }

    private fun abandonAudioFocus() {
        val ctx = appContext ?: return
        runCatching {
            val audio = ctx.getSystemService(Context.AUDIO_SERVICE)
                as android.media.AudioManager
            audioFocusRequest?.let { audio.abandonAudioFocusRequest(it) }
        }
        audioFocusRequest = null
    }
}
