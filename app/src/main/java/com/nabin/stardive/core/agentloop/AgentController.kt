package com.nabin.stardive.core.agentloop

import android.content.Context
import android.speech.tts.TextToSpeech
import com.nabin.stardive.core.actionmodels.ActionParser
import com.nabin.stardive.core.actionmodels.AgentAction
import com.nabin.stardive.shared.AgentState
import com.nabin.stardive.shared.DiagnosticsLog
import com.nabin.stardive.core.actionmodels.LocalCommands
import com.nabin.stardive.core.auth.AuthController
import com.nabin.stardive.core.actionmodels.ProviderClient
import com.nabin.stardive.shared.AgentMode
import com.nabin.stardive.shared.AppLaunchLogic
import com.nabin.stardive.shared.WatchdogLogic
import com.nabin.stardive.shared.AppNotes
import com.nabin.stardive.shared.DeciderHeuristic
import com.nabin.stardive.shared.DemoScript
import com.nabin.stardive.shared.ExcludeList
import com.nabin.stardive.shared.FreeModels
import com.nabin.stardive.shared.ProviderFailover
import com.nabin.stardive.core.actionmodels.ProviderException
import com.nabin.stardive.shared.HighlightRect
import com.nabin.stardive.shared.Providers
import com.nabin.stardive.shared.Risk
import com.nabin.stardive.shared.SafetyGate
import com.nabin.stardive.shared.ScreenChange
import com.nabin.stardive.shared.SessionLog
import com.nabin.stardive.shared.CursorLogic
import com.nabin.stardive.shared.CursorPhase
import com.nabin.stardive.shared.CursorState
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

    /** Last instant action, for "again" / "a little more". */
    @Volatile private var lastInstant: AgentAction? = null

    /**
     * Watchdog progress clock (v1.3.9): updated on every action
     * executed, provider chunk, and state change. 30s without an
     * update cancels the command gracefully (WatchdogLogic).
     */
    @Volatile private var lastProgressAtMs: Long = 0L

    fun markProgress() {
        lastProgressAtMs = System.currentTimeMillis()
    }

    /** Plain failure message from the last execute(), if any. */
    @Volatile private var pendingFailureMessage: String? = null

    /** True when the last OpenApp landed directly on search results. */
    @Volatile private var lastOpenSearched: Boolean = false

    /**
     * 30s inactivity watchdog for one command job. On expiry:
     * disconnect any hung provider read, cancel the job, remove
     * border/cursor/subtitle (agentOverlaySuppressed until the next
     * command), keep the pill with a plain message, and let the
     * Talk session's onFinished restore Listening.
     */
    private fun startWatchdog(context: Context, watched: Job) {
        scope.launch {
            while (watched.isActive) {
                delay(1_000)
                if (!watched.isActive || job !== watched) return@launch
                if (!WatchdogLogic.isStale(
                        lastProgressAtMs, System.currentTimeMillis())) continue
                val doing = AgentState.state.value.doing
                DiagnosticsLog.log(
                    "Watchdog: no progress for " +
                        "${WatchdogLogic.INACTIVITY_TIMEOUT_MS / 1000}s " +
                        "(doing=\"$doing\") — cancelling command",
                    isError = true)
                SessionLog.record("error",
                    "Watchdog cancelled command after 30s without progress")
                ProviderClient.cancelActiveRequest()
                AgentState.update {
                    it.copy(
                        running = false, countdown = 0,
                        doing = WatchdogLogic.TIMEOUT_MESSAGE,
                        status = WatchdogLogic.TIMEOUT_MESSAGE,
                        lastError = WatchdogLogic.TIMEOUT_MESSAGE,
                        cursor = CursorState(), highlight = null,
                        overlaysHiddenForScreenshot = false,
                        agentOverlaySuppressed = true
                    )
                }
                watched.cancel()
                // Keep the pill up with the message; a Talk session
                // keeps it anyway and resumes Listening via onFinished.
                hideOverlaySoon(context, delayMs = 12_000)
                return@launch
            }
        }
    }

    fun stop(context: Context, reason: String = "Stopped") {
        sessionStopHook?.invoke()
        ProviderClient.cancelActiveRequest()
        job?.cancel()
        job = null
        TtsSpeaker.stop()
        AgentState.update {
            it.copy(running = false, countdown = 0, doing = reason, status = reason,
                cursor = CursorState(), highlight = null,
                overlaysHiddenForScreenshot = false)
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
        markProgress()
        pendingFailureMessage = null
        lastOpenSearched = false
        AgentState.update {
            it.copy(
                heard = trimmed,
                lastError = "",
                agentOverlaySuppressed = false,
                overlaysHiddenForScreenshot = false,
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
        // Compound "open YouTube and search for free fire": open the
        // app locally and instantly (verified foreground), instead
        // of spending a model round just to open it. YouTube lands
        // straight on search results; other apps hand the search
        // remainder to the agent loop with the app already open.
        // Background mode acts exactly like Drive here — it only
        // differs in not bringing Stardive forward (AgentMode.acts).
        val compound = AppLaunchLogic.parseOpenSearch(trimmed)
        if (compound != null) {
            job?.cancel()
            OverlayService.start(context)
            AgentState.update {
                it.copy(running = true,
                    doing = "Opening ${AppLaunchLogic.displayName(compound.appName)}…",
                    status = "Working on: $trimmed", countdown = 0)
            }
            val compoundJob = scope.launch {
                val result = execute(
                    context,
                    AgentAction.OpenApp(compound.appName, compound.query),
                    emptyList(), trimmed)
                when {
                    result == Outcome.FAILED -> {
                        val message = pendingFailureMessage
                            ?: AppLaunchLogic.failureMessage(compound.appName)
                        AgentState.update {
                            it.copy(running = false, doing = message,
                                status = message, lastError = message,
                                cursor = CursorState(), highlight = null)
                        }
                        DiagnosticsLog.log(message, isError = true)
                        hideOverlaySoon(context, delayMs = 12_000)
                    }
                    lastOpenSearched -> {
                        val message = "Searched " +
                            "${AppLaunchLogic.displayName(compound.appName)} " +
                            "for \"${compound.query}\""
                        AgentState.update {
                            it.copy(running = false, doing = message,
                                status = "Done: $message")
                        }
                        DiagnosticsLog.log(message)
                        hideOverlaySoon(context)
                    }
                    else -> runAgentLoop(
                        context,
                        "Search for \"${compound.query}\" in " +
                            "${AppLaunchLogic.displayName(compound.appName)} " +
                            "(${AppLaunchLogic.displayName(compound.appName)} " +
                            "is already open)")
                }
            }
            job = compoundJob
            startWatchdog(context, compoundJob)
            compoundJob.invokeOnCompletion { onFinished?.invoke() }
            return
        }
        if (local != null) {
            // stop/home/scroll/back run locally with no model call.
            job?.cancel()
            OverlayService.start(context)
            AgentState.update {
                it.copy(running = true, doing = local.describe(),
                    status = "Working on: $trimmed", countdown = 0)
            }
            val localJob = scope.launch {
                val action = if (local is AgentAction.RepeatLast) {
                    lastInstant ?: AgentAction.Scroll("down")
                } else local
                if (local !is AgentAction.RepeatLast) lastInstant = local
                val result = execute(context, action, emptyList(), trimmed)
                if (result == Outcome.FAILED) {
                    val message = pendingFailureMessage
                        ?: "Couldn't do that — try again."
                    AgentState.update {
                        it.copy(running = false, doing = message,
                            status = message, lastError = message,
                            cursor = CursorState(), highlight = null)
                    }
                    hideOverlaySoon(context, delayMs = 12_000)
                } else {
                    AgentState.update {
                        it.copy(running = false, doing = local.describe(), status = "Done: ${local.describe()}")
                    }
                    hideOverlaySoon(context)
                }
            }
            job = localJob
            localJob.invokeOnCompletion { onFinished?.invoke() }
            return
        }

        job?.cancel()
        // Pill/border/subtitle up BEFORE any provider call, showing
        // the command, so there is never a silent black/blank wait.
        OverlayService.start(context)
        AgentState.update {
            it.copy(running = true, doing = "Thinking…",
                status = "Working on: $trimmed", countdown = 0)
        }
        val loopJob = scope.launch { runAgentLoop(context, trimmed) }
        job = loopJob
        startWatchdog(context, loopJob)
        loopJob.invokeOnCompletion { onFinished?.invoke() }
    }

    private enum class Outcome { CONTINUE, DONE, FAILED, ABORTED }

    private suspend fun runAgentLoop(context: Context, goal: String) {
        val store = SettingsStore(context)
        var settings = store.load()
        // Retired model selection (e.g. NVIDIA Llama 3.2 vision, EOL
        // 2026-11): auto-switch to the live default and persist,
        // whatever the Always-free toggle says.
        FreeModels.migrateRetired(settings.provider,
            settings.effectiveModel()).takeIf { it.switched }?.let { route ->
            settings = settings.copy(provider = route.provider,
                providerModel = route.model)
            store.save(settings)
            route.notice?.let {
                DiagnosticsLog.log(it)
                SessionLog.record("info", it)
                AgentState.update { st -> st.copy(status = it) }
            }
        }
        // Always use free models: auto-switch a paid selection to the
        // best free route before anything else (and persist + tell user).
        if (settings.alwaysFreeModels) {
            val route = FreeModels.enforce(settings.provider,
                settings.effectiveModelChain().firstOrNull()
                    ?: settings.effectiveModel(),
                settings.effectiveBaseUrl()) { store.hasProviderKey(it) }
            if (route.switched) {
                settings = settings.copy(provider = route.provider,
                    providerModel = route.model)
                store.save(settings)
                route.notice?.let {
                    DiagnosticsLog.log(it)
                    SessionLog.record("info", it)
                    AgentState.update { st -> st.copy(status = it) }
                }
            }
        }
        var spec = Providers.byId(settings.provider)
        val isDemo = spec.kind == com.nabin.stardive.shared.ProviderSpec.Kind.DEMO
        var apiKey = store.providerKey(settings.provider)
        val service = StardiveAccessibilityService.instance
        val mode = AgentMode.fromId(settings.agentMode)
        SessionLog.record("info", "Command: $goal [${spec.label}, ${mode.label}]")

        fun failEarly(message: String) {
            AgentState.update {
                it.copy(running = false, doing = message, status = message,
                    lastError = message, cursor = CursorState(),
                    highlight = null, overlaysHiddenForScreenshot = false)
            }
            DiagnosticsLog.log(message, isError = true)
            if (settings.ttsEnabled) TtsSpeaker.speak(context, message, settings.voiceLanguage)
        }

        if (service == null && !isDemo) {
            val state = StardiveAccessibilityService.healthState(context)
            failEarly(
                if (state == com.nabin.stardive.shared.AccessibilityHealthState.ON_NOT_RUNNING)
                    "Accessibility toggle is ON but the service stopped " +
                        "(malfunctioning). Toggle “Stardive Agent” off and " +
                        "back on, then try again."
                else
                    "Accessibility service is off — enable “Stardive Agent” in Settings first."
            )
            return
        }
        if (spec.needsKey && apiKey.isNullOrBlank()) {
            failEarly("No ${spec.label} key yet — add one in Settings → API Keys, or pick Demo.")
            return
        }
        com.nabin.stardive.shared.Providers.baseUrlError(settings.effectiveBaseUrl())
            ?.takeIf { spec.kind != com.nabin.stardive.shared.ProviderSpec.Kind.DEMO }
            ?.let { failEarly(it); return }
        // OpenRouter keeps its Automatic/preset chain (free chain when
        // Always use free models is on); others use the single model.
        var models = settings.effectiveModelChain()
        if (models.isEmpty() || models.all { it.isBlank() }) {
            failEarly("No model selected — set a model in Settings → Models.")
            return
        }
        // Hard guard: never make a paid network call while the toggle
        // is on, even if settings were edited around the picker.
        if (settings.alwaysFreeModels) {
            val paid = models.firstOrNull {
                !FreeModels.isFree(settings.provider, it, settings.effectiveBaseUrl())
            }
            if (paid != null) {
                failEarly(FreeModels.blockMessage(settings.provider, paid))
                return
            }
        }
        if (isDemo) {
            OverlayService.start(context)
            AgentState.update { it.copy(running = true, doing = "Demo…", modeLabel = mode.label) }
            for (line in DemoScript.linesFor(goal)) {
                val action = ActionParser.parseLine(line) ?: continue
                val result = execute(context, action, service?.collectElements() ?: emptyList(), goal)
                if (result == Outcome.DONE || result == Outcome.FAILED) break
            }
            AgentState.update { it.copy(running = false, doing = "Demo finished", status = "Done: Demo finished") }
            hideOverlaySoon(context)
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
                // Service may have died mid-command (HyperOS kill /
                // crash): wait briefly for it to rebind and resume
                // instead of crashing on a stale instance.
                if (StardiveAccessibilityService.instance == null) {
                    AgentState.update {
                        it.copy(doing = "Accessibility service stopped — waiting for it to restart…")
                    }
                    var waitedMs = 0
                    while (StardiveAccessibilityService.instance == null &&
                        waitedMs < 10000) {
                        delay(500); waitedMs += 500
                    }
                    if (StardiveAccessibilityService.instance == null) {
                        outcome = Outcome.FAILED
                        finalMessage =
                            "Accessibility service stopped and did not restart. " +
                                "Toggle “Stardive Agent” off and back on, enable " +
                                "Autostart + Battery: No restrictions, then retry."
                        break
                    }
                    DiagnosticsLog.log("Accessibility service rebound — resuming")
                }
                val service = StardiveAccessibilityService.instance!!
                // Let the UI settle after the previous round's actions.
                if (step > 1) delay(700)
                if (ExcludeList.isExcluded(service!!.foregroundPackage, settings.excludedApps)) {
                    outcome = Outcome.FAILED
                    finalMessage = "“${service.foregroundPackage}” is on your excluded-apps list — Stardive won't read or act there."
                    break
                }
                val observeStart = System.currentTimeMillis()
                val elements = service.collectElements()
                SessionLog.record("observation",
                    "Step $step: ${elements.size} elements in ${service.foregroundPackage ?: "?"}",
                    System.currentTimeMillis() - observeStart)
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

                // Change-gated: if nothing changed since last round, wait
                // briefly for a content-change event before spending a
                // model round on the same screen.
                if (step > 1 && !ScreenChange.changed(lastSignature?.hashCode(), signature)) {
                    val before = service.contentChangeCount
                    var waited = 0
                    while (waited < 1500 && service.contentChangeCount == before) {
                        delay(150); waited += 150
                    }
                }
                // Overlays are not FLAG_SECURE any more (that made
                // recordings black), so hide border/cursor/subtitle/
                // highlight briefly for the model screenshot, then
                // restore them. The pill stays visible throughout.
                val screenshot = if (settings.includeScreenshot) {
                    AgentState.update {
                        it.copy(overlaysHiddenForScreenshot = true) }
                    try {
                        delay(150) // let WindowManager detach them
                        service.screenshotBase64()
                    } finally {
                        AgentState.update {
                            it.copy(overlaysHiddenForScreenshot = false) }
                    }
                } else null
                markProgress() // observation complete = progress

                val (screenW, screenH) = service.displaySize()
                val note = AppNotes.noteFor(service.foregroundPackage, settings.appNotes)
                val userPrompt = PromptBuilder.userPrompt(
                    goal = if (note != null) "$goal\n(Note for this app: $note)" else goal,
                    packageName = service.foregroundPackage,
                    elements = elements,
                    history = history,
                    screenWidth = screenW,
                    screenHeight = screenH
                )

                var actionsThisRound = 0
                var lastError: Exception? = null
                var roundOutcome = Outcome.CONTINUE
                var allLimitedMessage: String? = null
                val triedProviders = mutableSetOf(settings.provider)
                routeLoop@ while (true) {
                var failError: ProviderException? = null
                var answered = false
                models = ProviderFailover.DeadModels.filter(
                    settings.provider, models)
                if (models.isEmpty()) {
                    // Every model on this provider is retired/dead:
                    // fail over to the next keyed provider.
                    failError = ProviderException(
                        "${spec.label} model unavailable: all models retired",
                        410)
                }

                for ((modelIndex, model) in models.withIndex()) {
                    var attempt = 0
                    while (true) {
                    try {
                        AgentState.update { it.copy(doing = "Thinking…") }
                        val inferStart = System.currentTimeMillis()
                        val actionsBefore = actionsThisRound
                        // Round cap 45s even if chunks keep arriving;
                        // the 30s inactivity watchdog fires first when
                        // nothing arrives at all (v1.3.9, was 75s).
                        markProgress()
                        val reply = kotlinx.coroutines.withTimeoutOrNull(
                            WatchdogLogic.PROVIDER_ROUND_TIMEOUT_MS) {
                            ProviderClient.streamActions(
                                spec = spec,
                                baseUrl = settings.effectiveBaseUrl(),
                                apiKey = apiKey,
                                model = model,
                                systemPrompt = PromptBuilder.systemPrompt(),
                                userPrompt = userPrompt,
                                screenshotBase64 = screenshot,
                                onProgress = { markProgress() }
                            ) { line ->
                                markProgress()
                                val action = ActionParser.parseLine(line)
                                    ?: return@streamActions true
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
                                        finalMessage =
                                            (action as? AgentAction.Fail)?.reason
                                                ?: pendingFailureMessage
                                                ?: "Could not complete"
                                    }
                                    Outcome.ABORTED -> {
                                        roundOutcome = Outcome.ABORTED
                                        finalMessage = "Cancelled during safety countdown"
                                    }
                                    Outcome.CONTINUE -> Unit
                                }
                                roundOutcome == Outcome.CONTINUE
                            }
                        } ?: throw ProviderException(
                            "${spec.label} timeout: no reply in " +
                                "${WatchdogLogic.PROVIDER_ROUND_TIMEOUT_MS / 1000}s",
                            504)
                        if (actionsThisRound == actionsBefore &&
                            roundOutcome == Outcome.CONTINUE) {
                            throw ProviderException(
                                "${spec.label} empty response", 502)
                        }
                        SessionLog.record("inference", "Model $model round $step",
                            System.currentTimeMillis() - inferStart)
                        store.recordProviderSuccess(settings.provider)
                        lastError = null
                        answered = true
                        break
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        val pe = e as? ProviderException
                            ?: ProviderException("${spec.label}: ${e.message}", 0)
                        lastError = pe
                        val plain = ProviderFailover.plainMessage(
                            spec.label, pe.statusCode, pe.message)
                        // Detail (raw status/JSON) goes to Diagnostics only.
                        DiagnosticsLog.log(
                            "Model $model failed: ${pe.message}",
                            isError = actionsThisRound == 0)
                        if (ProviderFailover.classify(pe.statusCode,
                                pe.message) ==
                            ProviderFailover.ErrorKind.MODEL_UNAVAILABLE) {
                            // Retired/gone: skip permanently this
                            // session, continue with the next model /
                            // provider in this same command.
                            ProviderFailover.DeadModels.mark(
                                settings.provider, model)
                            DiagnosticsLog.log(
                                "Model $model is no longer available — " +
                                    "skipping it for this session")
                            if (actionsThisRound == 0) {
                                AgentState.update { it.copy(
                                    doing = "$plain — trying another model…") }
                            }
                        }
                        store.recordProviderError(settings.provider, plain,
                            pe.message.orEmpty())
                        if (actionsThisRound > 0) {
                            // Already acted: don't retry this step, but
                            // cool this provider down + switch for the
                            // next step so we don't hit it again.
                            failError = pe
                            break
                        }
                        // Transient/network/empty: retry same model with
                        // backoff (max 2) before model/provider fallback.
                        if (ProviderFailover.isRetryable(pe.statusCode, pe.message) &&
                            attempt < 2) {
                            attempt++
                            AgentState.update { it.copy(
                                doing = "$plain — retrying…") }
                            delay(ProviderFailover.backoffMs(attempt - 1,
                                pe.retryAfterSeconds,
                                (0..400).random().toLong()))
                            continue
                        }
                        if (ProviderFailover.isFailoverError(
                                pe.statusCode, pe.message)) {
                            failError = pe
                        }
                        break
                    }
                    }
                    if (answered || actionsThisRound > 0) break
                    if (modelIndex < models.lastIndex) {
                        AgentState.update { it.copy(
                            doing = "Trying another ${spec.label} model…") }
                    }
                }

                val failure = failError
                if (failure == null || answered) break@routeLoop
                // Any provider failure: cooldown + fail over in the
                // user's order, retry this step on the next provider
                // (or, if actions already ran, switch for next step).
                val now = System.currentTimeMillis()
                val plain = ProviderFailover.plainMessage(
                    spec.label, failure.statusCode, failure.message)
                val cooldown = ProviderFailover.cooldownMs(
                    failure.statusCode, failure.message,
                    failure.retryAfterSeconds)
                store.setCooldown(settings.provider, now + cooldown)
                SessionLog.record("info",
                    "$plain (${failure.statusCode}); cooldown ${cooldown / 1000}s")
                val next = ProviderFailover.candidates(
                    settings.fallbackOrder, settings.alwaysFreeModels,
                    settings.provider, { store.hasProviderKey(it) },
                    { store.cooldownUntil(it) }, now,
                    settings.effectiveBaseUrl())
                    .firstOrNull { it !in triedProviders }
                if (next == null) {
                    if (actionsThisRound == 0) {
                        val earliest = store.activeCooldowns(now)
                            .minByOrNull { it.second }?.second
                        allLimitedMessage = "$plain. No other provider " +
                            "available — add another key in Settings → " +
                            "API Keys" + if (earliest != null)
                                ", or retry after " +
                                java.text.DateFormat.getTimeInstance(
                                    java.text.DateFormat.SHORT)
                                    .format(java.util.Date(earliest)) + "."
                            else ", or pick Demo."
                    }
                    break@routeLoop
                }
                markProgress() // provider switch = progress
                triedProviders += next
                val nextModel = ProviderFailover.defaultModelFor(next)
                val switchMsg = "$plain — switched to " +
                    Providers.byId(next).label
                AgentState.update {
                    it.copy(doing = switchMsg, status = switchMsg)
                }
                DiagnosticsLog.log(switchMsg)
                SessionLog.record("info", "$switchMsg ($nextModel)")
                settings = settings.copy(provider = next, providerModel = nextModel)
                store.save(settings)
                spec = Providers.byId(next)
                apiKey = store.providerKey(next)
                models = settings.effectiveModelChain()
                lastError = null
                if (actionsThisRound > 0) break@routeLoop // next step uses new provider
                if (next == "demo") {
                    for (line in DemoScript.linesFor(goal)) {
                        val action = ActionParser.parseLine(line) ?: continue
                        actionsThisRound++
                        val result = execute(context, action, elements, goal)
                        if (result == Outcome.DONE || result == Outcome.FAILED) {
                            roundOutcome = result
                            finalMessage = "Demo finished (providers unavailable)"
                            break
                        }
                    }
                    break@routeLoop
                }
                } // routeLoop

                if (allLimitedMessage != null && actionsThisRound == 0) {
                    outcome = Outcome.FAILED
                    finalMessage = allLimitedMessage!!
                    break
                }
                if (lastError != null && actionsThisRound == 0) {
                    outcome = Outcome.FAILED
                    finalMessage = ProviderFailover.plainMessage(
                        spec.label,
                        (lastError as? ProviderException)?.statusCode ?: 0,
                        lastError.message) +
                        ". I tried the other available models and " +
                        "providers. Try again, or check Settings → Doctor."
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
            DiagnosticsLog.log(
                "Agent error: ${e.javaClass.simpleName}: ${e.message}",
                isError = true)
            finalMessage = "Something went wrong while running that — " +
                "details are in Settings → Diagnostics. Try again."
        }

        val isError = outcome == Outcome.FAILED
        if (isError) {
            finalMessage = ProviderFailover.sanitizeUserMessage(finalMessage)
        }
        AgentState.update {
            it.copy(
                running = false,
                countdown = 0,
                doing = finalMessage,
                status = if (isError) finalMessage else "Done: $finalMessage",
                lastError = if (isError) finalMessage else it.lastError,
                cursor = CursorState(), highlight = null,
                overlaysHiddenForScreenshot = false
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
        markProgress()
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

        val mode = AgentMode.fromId(settings.agentMode)
        // Companion highlight: show the target before acting / pointing.
        val targetEl = when (action) {
            is AgentAction.TapElement -> elements.firstOrNull { it.index == action.index }
            is AgentAction.LongPressElement -> elements.firstOrNull { it.index == action.index }
            else -> null
        }
        if (targetEl != null) {
            AgentState.update { it.copy(highlight = HighlightRect(
                targetEl.left, targetEl.top, targetEl.right, targetEl.bottom,
                targetEl.label)) }
        }
        // Visible agent cursor: animate to target before acting so the
        // user sees every click/scroll/type the app does.
        if (settings.showCursor) {
            animateCursor(context, action, elements, description, mode.acts)
        }
        // Dry-run / Guide: plan and point, never act (Freefall modes).
        if (!mode.acts && action !is AgentAction.Speak &&
            action !is AgentAction.Done && action !is AgentAction.Fail &&
            action !is AgentAction.Wait && action !is AgentAction.Confirm) {
            val verb = if (mode == AgentMode.GUIDE) "Guide: would" else "Dry-run: would"
            val msg = "$verb ${description.replaceFirstChar { it.lowercase() }}"
            AgentState.update { it.copy(doing = msg, status = msg, modeLabel = mode.label) }
            DiagnosticsLog.log(msg)
            SessionLog.record("dispatch", msg, 0)
            if (mode == AgentMode.GUIDE && settings.ttsEnabled) {
                TtsSpeaker.speak(context, msg, settings.voiceLanguage)
            }
            delay(900)
            return Outcome.CONTINUE
        }
        // Safety gate: risk classification; credentials/payments always
        // confirm even when countdowns are skipped.
        var risk = when {
            action is AgentAction.Confirm -> SafetyGate.classify(
                (action as AgentAction.Confirm).what).let {
                if (it == Risk.SAFE) Risk.RISKY else it }
            action is AgentAction.TapElement || action is AgentAction.LongPressElement ->
                SafetyGate.classify(label)
            else -> Risk.SAFE
        }
        // Optional decider: heuristic by default; model decider when enabled.
        if (settings.deciderEnabled && risk == Risk.SAFE &&
            (action is AgentAction.TapElement || action is AgentAction.LongPressElement)) {
            val spec = Providers.byId(settings.provider)
            val verdict = runCatching {
                if (settings.deciderModel.isNotBlank() &&
                    spec.kind != com.nabin.stardive.shared.ProviderSpec.Kind.DEMO &&
                    (!settings.alwaysFreeModels || FreeModels.isFree(
                        settings.provider, settings.deciderModel,
                        settings.effectiveBaseUrl()))) {
                    ProviderClient.decide(spec, settings.effectiveBaseUrl(),
                        SettingsStore(context).providerKey(settings.provider),
                        settings.deciderModel,
                        "Is tapping \"$label\" risky (send/delete/pay/credentials)?")
                } else if (DeciderHeuristic.isRisky(label)) "yes" else "no"
            }.getOrDefault("no")
            if (verdict.startsWith("yes")) risk = Risk.RISKY
            SessionLog.record("info", "Decider on \"$label\": $verdict")
        }
        if (SafetyGate.needsCountdown(risk, settings.skipCountdown, settings.countdownSeconds)) {
            AgentState.countdownCancelled = false
            for (remaining in settings.countdownSeconds downTo 1) {
                markProgress()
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

        AgentState.update { it.copy(doing = description, modeLabel = mode.label) }
        DiagnosticsLog.log(description)
        val dispatchStart = System.currentTimeMillis()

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
            is AgentAction.TapPoint -> {
                val (w, h) = service!!.displaySize()
                service.tap(if (action.x < 0) w / 2 else action.x,
                    if (action.y < 0) h / 2 else action.y)
            }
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
            is AgentAction.OpenApp -> {
                // Verified launch: known package -> label query ->
                // web fallback, foreground polled ~6s with one retry.
                val result = service!!.openAppVerified(
                    action.name, action.searchQuery)
                lastOpenSearched = result.searched
                markProgress()
                if (!result.success) {
                    pendingFailureMessage = result.message
                    DiagnosticsLog.log(
                        "Open ${action.name} failed: ${result.message} " +
                            "(package=${result.packageName ?: "?"}, " +
                            "foreground=${service.currentForegroundPackage() ?: "?"})",
                        isError = true)
                }
                result.success
            }
            AgentAction.Home -> service!!.goHome()
            AgentAction.Back -> service!!.goBack()
            AgentAction.Recents -> service!!.goRecents()
            AgentAction.Enter -> service!!.pressEnter()
            is AgentAction.Zoom -> service!!.zoom(action.zoomIn)
            is AgentAction.Volume -> volume(context, action.direction)
            is AgentAction.Flashlight -> flashlight(context, action.on)
            AgentAction.Next -> service!!.swipeDirection("left")
            AgentAction.Previous -> service!!.swipeDirection("right")
            AgentAction.RepeatLast -> true // resolved before execute for instant commands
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

        SessionLog.record(if (ok) "result" else "error", description,
            System.currentTimeMillis() - dispatchStart)
        markProgress()
        if (!ok) {
            DiagnosticsLog.log("Action failed: $description", isError = true)
        }
        AgentState.update { it.copy(highlight = null) }
        if (!ok && action is AgentAction.OpenApp) return Outcome.FAILED
        // Settle time so the next action/round sees the new screen.
        delay(
            when (action) {
                is AgentAction.OpenApp -> 800
                is AgentAction.TypeText -> 500
                else -> 650
            }
        )
        return Outcome.CONTINUE
    }

    private suspend fun animateCursor(
        context: Context, action: AgentAction,
        elements: List<ScreenElement>, description: String, acts: Boolean
    ) {
        val service = StardiveAccessibilityService.instance
        val (w, h) = service?.displaySize() ?: (1080 to 2400)
        val target: Pair<Int, Int>? = when (action) {
            is AgentAction.TapElement ->
                elements.firstOrNull { it.index == action.index }
                    ?.let { it.centerX to it.centerY }
            is AgentAction.LongPressElement ->
                elements.firstOrNull { it.index == action.index }
                    ?.let { it.centerX to it.centerY }
            is AgentAction.TapPoint ->
                (if (action.x < 0) w / 2 else action.x) to
                    (if (action.y < 0) h / 2 else action.y)
            is AgentAction.LongPressPoint -> action.x to action.y
            is AgentAction.SwipePoints -> action.x2 to action.y2
            is AgentAction.Swipe, is AgentAction.Scroll, AgentAction.Next,
            AgentAction.Previous -> w / 2 to h / 2
            is AgentAction.TypeText -> w / 2 to (h * 0.7).toInt()
            else -> null
        } ?: return
        val (targetX, targetY) = target!!
        val phase = CursorLogic.phaseFor(description, acts)
        val start = AgentState.state.value.cursor
        val fromX = if (start.visible) start.x else w / 2
        val fromY = if (start.visible) start.y else h / 3
        // Move (smoothstep) ~300ms.
        val steps = 10
        for (i in 1..steps) {
            val t = i.toFloat() / steps
            AgentState.update { it.copy(cursor = CursorState(
                CursorLogic.interpolate(fromX, targetX, t),
                CursorLogic.interpolate(fromY, targetY, t),
                CursorPhase.MOVING, description)) }
            delay(30)
        }
        // Action phase: ripple / trail / typing / long-press ring.
        val trail = when (action) {
            is AgentAction.SwipePoints ->
                CursorLogic.trailPoints(action.x1, action.y1, action.x2, action.y2)
            is AgentAction.Swipe -> when (action.direction) {
                "up" -> CursorLogic.trailPoints(w / 2, (h * .75).toInt(), w / 2, (h * .3).toInt())
                "down" -> CursorLogic.trailPoints(w / 2, (h * .3).toInt(), w / 2, (h * .75).toInt())
                "left" -> CursorLogic.trailPoints((w * .85).toInt(), h / 2, (w * .15).toInt(), h / 2)
                else -> CursorLogic.trailPoints((w * .15).toInt(), h / 2, (w * .85).toInt(), h / 2)
            }
            is AgentAction.Scroll -> when (action.direction) {
                "down" -> CursorLogic.trailPoints(w / 2, (h * .75).toInt(), w / 2, (h * .3).toInt())
                "up" -> CursorLogic.trailPoints(w / 2, (h * .3).toInt(), w / 2, (h * .75).toInt())
                "left" -> CursorLogic.trailPoints((w * .85).toInt(), h / 2, (w * .15).toInt(), h / 2)
                else -> CursorLogic.trailPoints((w * .15).toInt(), h / 2, (w * .85).toInt(), h / 2)
            }
            else -> emptyList()
        }
        if (phase == CursorPhase.LONG_PRESS && acts) {
            for (i in 1..10) {
                AgentState.update { it.copy(cursor = CursorState(
                    targetX, targetY, phase, description,
                    progress = i / 10f)) }
                delay(60)
            }
        } else {
            AgentState.update { it.copy(cursor = CursorState(
                targetX, targetY, phase, description, trail)) }
            delay(if (phase == CursorPhase.TYPING) 500 else 350)
        }
    }

    private fun volume(context: Context, direction: String): Boolean {
        val audio = context.getSystemService(Context.AUDIO_SERVICE)
            as android.media.AudioManager
        val dir = when (direction) {
            "up" -> android.media.AudioManager.ADJUST_RAISE
            "down" -> android.media.AudioManager.ADJUST_LOWER
            else -> android.media.AudioManager.ADJUST_MUTE
        }
        audio.adjustStreamVolume(
            android.media.AudioManager.STREAM_MUSIC, dir,
            android.media.AudioManager.FLAG_SHOW_UI)
        return true
    }

    private fun flashlight(context: Context, on: Boolean): Boolean {
        val camera = context.getSystemService(Context.CAMERA_SERVICE)
            as android.hardware.camera2.CameraManager
        val id = camera.cameraIdList.firstOrNull { camId ->
            camera.getCameraCharacteristics(camId)
                .get(android.hardware.camera2.CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
        } ?: return false
        return runCatching { camera.setTorchMode(id, on); true }.getOrDefault(false)
    }

    private fun hideOverlaySoon(context: Context, delayMs: Long = 4000) {
        scope.launch {
            delay(delayMs)
            val state = AgentState.state.value
            if (!state.running && !state.listening && !state.sessionActive && state.countdown == 0) {
                OverlayService.stop(context)
            }
        }
    }
}
