package com.nabin.stardive.core.agentloop

import android.content.Context
import android.speech.tts.TextToSpeech
import com.nabin.stardive.core.actionmodels.ActionParser
import com.nabin.stardive.core.actionmodels.AgentAction
import com.nabin.stardive.shared.AgentState
import com.nabin.stardive.shared.DiagnosticsLog
import com.nabin.stardive.core.actionmodels.LocalCommands
import com.nabin.stardive.core.auth.AuthController
import com.nabin.stardive.core.actionmodels.OpenRouterClient
import com.nabin.stardive.core.actionmodels.PromptBuilder
import com.nabin.stardive.core.actionmodels.RiskyDetector
import com.nabin.stardive.core.actionmodels.ScreenElement
import com.nabin.stardive.shared.SettingsStore
import com.nabin.stardive.widgets.OverlayService
import com.nabin.stardive.core.runnerclient.StardiveAccessibilityService
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.util.Locale

/** Speaks short feedback when enabled in Settings. */
object TtsSpeaker {
    private var tts: TextToSpeech? = null
    @Volatile private var ready = false

    fun speak(context: Context, text: String, languageTag: String) {
        if (text.isBlank()) return
        val appContext = context.applicationContext
        if (tts == null) {
            tts = TextToSpeech(appContext) { status ->
                ready = status == TextToSpeech.SUCCESS
                if (ready) {
                    tts?.language = Locale.forLanguageTag(languageTag)
                    tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "stardive")
                }
            }
        } else if (ready) {
            tts?.language = Locale.forLanguageTag(languageTag)
            tts?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "stardive")
        }
    }

    fun stop() {
        tts?.stop()
    }
}

object AgentController {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null

    val isRunning: Boolean get() = job?.isActive == true

    /**
     * Set by TalkSession while a continuous session is active so a stop
     * from anywhere (typed "stop", pill, UI) also ends listening.
     */
    @Volatile var sessionStopHook: (() -> Unit)? = null

    fun stop(context: Context, reason: String = "Stopped") {
        sessionStopHook?.invoke()
        job?.cancel()
        job = null
        TtsSpeaker.stop()
        AgentState.update {
            it.copy(running = false, countdown = 0, doing = reason, status = reason)
        }
        DiagnosticsLog.log(reason)
        hideOverlaySoon(context)
    }

    /**
     * Entry point for voice and typed commands. [onFinished] runs when
     * this command's job ends (done, failed, or cancelled by a newer
     * command) so a continuous session can resume listening.
     */
    fun run(context: Context, goal: String, onFinished: (() -> Unit)? = null) {
        val trimmed = goal.trim()
        if (trimmed.isBlank()) return
        val local = LocalCommands.match(trimmed)
        AgentState.update {
            it.copy(
                heard = trimmed,
                lastError = "",
                utterances = (it.utterances + trimmed).takeLast(20)
            )
        }
        DiagnosticsLog.log("Command: \"$trimmed\"")

        if (LocalCommands.isStop(local)) {
            stop(context, "Stopped")
            return
        }
        // Required login: no command (voice or typed) runs signed out.
        AuthController.blockedMessage()?.let { message ->
            AgentState.update {
                it.copy(
                    running = false, doing = message,
                    status = message, lastError = message
                )
            }
            DiagnosticsLog.log(message, isError = true)
            onFinished?.invoke()
            return
        }
        if (local != null) {
            // stop/home/scroll/back run locally with no model call.
            job?.cancel()
            val localJob = scope.launch {
                OverlayService.start(context)
                execute(context, local, emptyList(), trimmed)
                AgentState.update {
                    it.copy(running = false, doing = local.describe(), status = "Done: ${local.describe()}")
                }
                hideOverlaySoon(context)
            }
            job = localJob
            localJob.invokeOnCompletion { onFinished?.invoke() }
            return
        }

        job?.cancel()
        val loopJob = scope.launch { runAgentLoop(context, trimmed) }
        job = loopJob
        loopJob.invokeOnCompletion { onFinished?.invoke() }
    }

    private enum class Outcome { CONTINUE, DONE, FAILED, ABORTED }

    private suspend fun runAgentLoop(context: Context, goal: String) {
        val store = SettingsStore(context)
        val settings = store.load()
        val apiKey = store.apiKey()
        val service = StardiveAccessibilityService.instance

        fun failEarly(message: String) {
            AgentState.update {
                it.copy(running = false, doing = message, status = message, lastError = message)
            }
            DiagnosticsLog.log(message, isError = true)
            if (settings.ttsEnabled) TtsSpeaker.speak(context, message, settings.voiceLanguage)
        }

        if (service == null) {
            failEarly("Accessibility service is off — enable “Stardive Agent” in Settings first.")
            return
        }
        if (apiKey.isNullOrBlank()) {
            failEarly("No OpenRouter key yet — add one in Settings → API key.")
            return
        }
        val models = settings.modelChain()
        if (models.isEmpty()) {
            failEarly("No model selected — pick Automatic or enter a custom model ID.")
            return
        }

        OverlayService.start(context)
        AgentState.update {
            it.copy(running = true, doing = "Thinking…", status = "Working on: $goal", countdown = 0)
        }

        val history = mutableListOf<String>()
        var lastSignature: String? = null
        var unchangedRounds = 0
        var outcome = Outcome.CONTINUE
        var finalMessage = ""

        try {
            var step = 0
            while (step < settings.maxSteps && outcome == Outcome.CONTINUE) {
                step++
                // Let the UI settle after the previous round's actions.
                if (step > 1) delay(700)
                val elements = service.collectElements()
                val signature = (service.foregroundPackage ?: "") + "|" +
                    elements.joinToString(";") { it.signature() }
                if (signature == lastSignature) {
                    unchangedRounds++
                    if (unchangedRounds >= 3) {
                        outcome = Outcome.FAILED
                        finalMessage = "Screen isn't changing — stopping so I don't loop. Try rephrasing."
                        break
                    }
                } else {
                    unchangedRounds = 0
                    lastSignature = signature
                }

                val screenshot = if (settings.includeScreenshot) {
                    service.screenshotBase64()
                } else null

                val (screenW, screenH) = service.displaySize()
                val userPrompt = PromptBuilder.userPrompt(
                    goal = goal,
                    packageName = service.foregroundPackage,
                    elements = elements,
                    history = history,
                    screenWidth = screenW,
                    screenHeight = screenH
                )

                var actionsThisRound = 0
                var lastError: Exception? = null
                var roundOutcome = Outcome.CONTINUE

                for ((modelIndex, model) in models.withIndex()) {
                    try {
                        AgentState.update { it.copy(doing = "Thinking… ($model)") }
                        OpenRouterClient.streamActions(
                            apiKey = apiKey,
                            model = model,
                            systemPrompt = PromptBuilder.systemPrompt(),
                            userPrompt = userPrompt,
                            screenshotBase64 = screenshot
                        ) { line ->
                            val action = ActionParser.parseLine(line)
                                ?: return@streamActions true // ignore prose lines
                            actionsThisRound++
                            val result = execute(context, action, elements, goal)
                            val target = labelFor(action, elements)
                            history += action.describe(target) +
                                (if (target != null) " ($target)" else "") + " -> ok"
                            when (result) {
                                Outcome.DONE -> {
                                    roundOutcome = Outcome.DONE
                                    finalMessage = (action as? AgentAction.Done)?.summary ?: "Done"
                                }
                                Outcome.FAILED -> {
                                    roundOutcome = Outcome.FAILED
                                    finalMessage = (action as? AgentAction.Fail)?.reason
                                        ?: "Could not complete"
                                }
                                Outcome.ABORTED -> {
                                    roundOutcome = Outcome.ABORTED
                                    finalMessage = "Cancelled during safety countdown"
                                }
                                Outcome.CONTINUE -> Unit
                            }
                            // Keep streaming only while still continuing.
                            roundOutcome == Outcome.CONTINUE
                        }
                        lastError = null
                        break // model answered; don't try fallbacks
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        lastError = e
                        DiagnosticsLog.log(
                            "Model $model failed: ${e.message}", isError = actionsThisRound == 0
                        )
                        // Fall back only if nothing was executed yet this round.
                        if (actionsThisRound > 0 || modelIndex == models.lastIndex) break
                        AgentState.update { it.copy(doing = "Model failed, trying fallback…") }
                    }
                }

                if (lastError != null && actionsThisRound == 0) {
                    outcome = Outcome.FAILED
                    finalMessage = "Model request failed: ${lastError.message}"
                    break
                }
                if (actionsThisRound == 0) {
                    outcome = Outcome.FAILED
                    finalMessage = "The model returned no actions. Try again or pick another model."
                    break
                }
                outcome = roundOutcome
            }
            if (outcome == Outcome.CONTINUE) {
                outcome = Outcome.FAILED
                finalMessage = "Reached the ${settings.maxSteps}-step limit. Say the command again to continue."
            }
        } catch (e: CancellationException) {
            // stop() already updated the UI.
            return
        } catch (e: Exception) {
            outcome = Outcome.FAILED
            finalMessage = "Agent error: ${e.message}"
        }

        val isError = outcome == Outcome.FAILED
        AgentState.update {
            it.copy(
                running = false,
                countdown = 0,
                doing = finalMessage,
                status = if (isError) finalMessage else "Done: $finalMessage",
                lastError = if (isError) finalMessage else it.lastError
            )
        }
        DiagnosticsLog.log(finalMessage, isError = isError)
        if (settings.ttsEnabled && finalMessage.isNotBlank()) {
            TtsSpeaker.speak(context, finalMessage, settings.voiceLanguage)
        }
        hideOverlaySoon(context)
    }

    private fun labelFor(action: AgentAction, elements: List<ScreenElement>): String? =
        when (action) {
            is AgentAction.TapElement -> elements.firstOrNull { it.index == action.index }?.label
            is AgentAction.LongPressElement -> elements.firstOrNull { it.index == action.index }?.label
            else -> null
        }

    /** Execute one action, applying the draft guard and safety countdown. */
    private suspend fun execute(
        context: Context,
        action: AgentAction,
        elements: List<ScreenElement>,
        goal: String
    ): Outcome {
        val service = StardiveAccessibilityService.instance
        val settings = SettingsStore(context).load()
        val label = labelFor(action, elements)
        val description = action.describe(label)

        // Hard guard: draft-style requests never auto-tap Send/Post.
        if ((action is AgentAction.TapElement || action is AgentAction.LongPressElement) &&
            RiskyDetector.isDraftOnlyRequest(goal) &&
            RiskyDetector.isSendOrPostLabel(label)
        ) {
            val message = "Stopped before \"$label\" — draft is ready for you to review and send."
            AgentState.update { it.copy(doing = message, status = message) }
            DiagnosticsLog.log(message)
            return Outcome.DONE
        }

        // The model's `confirm "<what>"` and risky taps both get the
        // cancellable countdown, like the original's RiskGate.
        val risky = action is AgentAction.Confirm ||
            ((action is AgentAction.TapElement || action is AgentAction.LongPressElement) &&
                RiskyDetector.isRiskyLabel(label))
        if (risky && !settings.skipCountdown && settings.countdownSeconds > 0) {
            AgentState.countdownCancelled = false
            for (remaining in settings.countdownSeconds downTo 1) {
                AgentState.update {
                    it.copy(countdown = remaining, countdownLabel = description, doing = description)
                }
                delay(1000)
                if (AgentState.countdownCancelled) {
                    AgentState.update { it.copy(countdown = 0, doing = "Cancelled: $description") }
                    DiagnosticsLog.log("Cancelled risky action: $description")
                    return Outcome.ABORTED
                }
            }
            AgentState.update { it.copy(countdown = 0) }
        }

        AgentState.update { it.copy(doing = description) }
        DiagnosticsLog.log(description)

        if (service == null && action !is AgentAction.Speak &&
            action !is AgentAction.Done && action !is AgentAction.Fail &&
            action !is AgentAction.Wait && action !is AgentAction.Confirm
        ) {
            DiagnosticsLog.log("Accessibility service unavailable for: $description", isError = true)
            return Outcome.FAILED
        }

        val ok = when (action) {
            is AgentAction.TapElement -> {
                val el = elements.firstOrNull { it.index == action.index }
                if (el == null) {
                    DiagnosticsLog.log("Element #${action.index} not on screen", isError = true)
                    false
                } else service!!.tap(el.centerX, el.centerY)
            }
            is AgentAction.TapPoint -> service!!.tap(action.x, action.y)
            is AgentAction.LongPressElement -> {
                val el = elements.firstOrNull { it.index == action.index }
                if (el == null) false else service!!.longPress(el.centerX, el.centerY)
            }
            is AgentAction.LongPressPoint -> service!!.longPress(action.x, action.y)
            is AgentAction.TypeText -> service!!.typeText(action.text)
            is AgentAction.Swipe -> service!!.swipeDirection(action.direction)
            is AgentAction.SwipePoints ->
                service!!.swipe(action.x1, action.y1, action.x2, action.y2)
            is AgentAction.Scroll -> service!!.scrollDirection(action.direction)
            is AgentAction.OpenApp -> service!!.openAppByName(action.name).also {
                if (!it) DiagnosticsLog.log("App not found: ${action.name}", isError = true)
            }
            AgentAction.Home -> service!!.goHome()
            AgentAction.Back -> service!!.goBack()
            AgentAction.Recents -> service!!.goRecents()
            AgentAction.Enter -> service!!.pressEnter()
            is AgentAction.Wait -> { delay(action.millis); true }
            is AgentAction.Confirm -> true // countdown above already ran
            is AgentAction.Speak -> {
                if (settings.ttsEnabled) {
                    TtsSpeaker.speak(context, action.text, settings.voiceLanguage)
                }
                true
            }
            is AgentAction.Done -> return Outcome.DONE
            is AgentAction.Fail -> return Outcome.FAILED
        }

        if (!ok) {
            DiagnosticsLog.log("Action failed: $description", isError = true)
        }
        // Settle time so the next action/round sees the new screen.
        delay(
            when (action) {
                is AgentAction.OpenApp -> 1600
                is AgentAction.TypeText -> 500
                else -> 650
            }
        )
        return Outcome.CONTINUE
    }

    private fun hideOverlaySoon(context: Context) {
        scope.launch {
            delay(4000)
            val state = AgentState.state.value
            if (!state.running && !state.listening && !state.sessionActive && state.countdown == 0) {
                OverlayService.stop(context)
            }
        }
    }
}
