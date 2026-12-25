package com.nabin.stardive.shared

/**
 * Freefall-parity pure logic (v1.3.0): providers, modes, safety gate,
 * decider heuristic, demo script, exclude list, session log format.
 * Pure Kotlin so it is unit-testable on the JVM. Android equivalents of
 * Freefall (MIT) concepts, reimplemented — no Freefall code copied.
 */

enum class AgentMode(val id: String, val label: String, val blurb: String) {
    DRIVE("drive", "Drive", "Acts on your phone."),
    BACKGROUND("background", "Background", "Acts via Accessibility without bringing Stardive forward. Android has no separate pointer."),
    DRY_RUN("dry", "Dry-run", "Plans on the real screen and highlights targets. Clicks nothing."),
    GUIDE("guide", "Guide", "Explains and points. Never acts.");

    val acts: Boolean get() = this == DRIVE || this == BACKGROUND
    companion object {
        fun fromId(id: String): AgentMode = entries.firstOrNull { it.id == id } ?: DRIVE
    }
}

data class ProviderSpec(
    val id: String,
    val label: String,
    val defaultBaseUrl: String,
    val defaultModel: String,
    val needsKey: Boolean,
    val kind: Kind,
    val getKeyUrl: String,
    val badge: String
) {
    enum class Kind { OPENAI_COMPAT, ANTHROPIC, GEMINI, DEMO }
}

object Providers {
    val ALL = listOf(
        ProviderSpec("openrouter", "OpenRouter", "https://openrouter.ai/api/v1",
            "deepseek/deepseek-v4.1-flash-1214", true, ProviderSpec.Kind.OPENAI_COMPAT,
            "https://openrouter.ai/settings/keys", "OR"),
        ProviderSpec("openai", "OpenAI", "https://api.openai.com/v1",
            "gpt-5-mini", true, ProviderSpec.Kind.OPENAI_COMPAT,
            "https://platform.openai.com/api-keys", "OA"),
        ProviderSpec("anthropic", "Anthropic", "https://api.anthropic.com/v1",
            "claude-sonnet-4-5", true, ProviderSpec.Kind.ANTHROPIC,
            "https://console.anthropic.com/settings/keys", "An"),
        ProviderSpec("gemini", "Google Gemini", "https://generativelanguage.googleapis.com/v1beta",
            "gemini-2.5-flash", true, ProviderSpec.Kind.GEMINI,
            "https://aistudio.google.com/apikey", "Ge"),
        ProviderSpec("nvidia", "NVIDIA", "https://integrate.api.nvidia.com/v1",
            "nvidia/nemotron-3.5-super-vl-120b-a12b", true, ProviderSpec.Kind.OPENAI_COMPAT,
            "https://build.nvidia.com", "NV"),
        ProviderSpec("ollama", "Ollama (local/LAN)", "http://127.0.0.1:11434/v1",
            "llama3.1", false, ProviderSpec.Kind.OPENAI_COMPAT,
            "https://ollama.com", "Ol"),
        ProviderSpec("lmstudio", "LM Studio (local/LAN)", "http://127.0.0.1:1234/v1",
            "local-model", false, ProviderSpec.Kind.OPENAI_COMPAT,
            "https://lmstudio.ai", "LM"),
        ProviderSpec("vllm", "vLLM (local/LAN)", "http://127.0.0.1:8000/v1",
            "local-model", false, ProviderSpec.Kind.OPENAI_COMPAT,
            "https://docs.vllm.ai", "vL"),
        ProviderSpec("custom", "Custom OpenAI-compatible", "",
            "", false, ProviderSpec.Kind.OPENAI_COMPAT, "", "Cu"),
        ProviderSpec("demo", "Demo (no key, offline)", "",
            "demo", false, ProviderSpec.Kind.DEMO, "", "De")
    )

    fun byId(id: String): ProviderSpec = ALL.firstOrNull { it.id == id } ?: ALL.first()

    /** Parse Freefall-style `vendor:model`; returns provider id to model. */
    fun parseVendorModel(spec: String): Pair<String, String>? {
        val s = spec.trim()
        val idx = s.indexOf(':')
        if (idx <= 0) return null
        val vendor = s.substring(0, idx).lowercase()
        val model = s.substring(idx + 1).trim()
        if (model.isBlank()) return null
        val provider = ALL.firstOrNull { it.id == vendor } ?: return null
        return provider.id to model
    }

    /** Only loopback / private-LAN hosts may use cleartext http. */
    fun isLocalBaseUrl(url: String): Boolean {
        val host = url.substringAfter("://").substringBefore('/').substringBefore(':')
            .lowercase().trim('[', ']')
        if (host in setOf("127.0.0.1", "localhost", "::1")) return true
        val parts = host.split('.').mapNotNull { it.toIntOrNull() }
        if (parts.size != 4) return false
        return parts[0] == 10 || parts[0] == 192 && parts[1] == 168 ||
            parts[0] == 172 && parts[1] in 16..31
    }

    fun baseUrlError(url: String): String? = when {
        url.isBlank() -> "Enter a base URL, e.g. http://192.168.1.10:11434/v1"
        url.startsWith("https://") -> null
        url.startsWith("http://") && isLocalBaseUrl(url) -> null
        url.startsWith("http://") -> "Plain http is only allowed to your own computer (loopback/LAN). Use https for hosted providers."
        else -> "Base URL must start with https:// (or http:// to a local/LAN server)."
    }
}

/** Risk classification for the safety gate. */
enum class Risk { SAFE, RISKY, ALWAYS_CONFIRM }

object SafetyGate {
    private val alwaysWords = listOf(
        "pay", "payment", "password", "passcode", "pin", "otp",
        "one-time code", "verification code", "card number", "cvv",
        "transfer", "withdraw", "sign in", "log in", "login", "signature"
    )
    private val riskyWords = listOf(
        "send", "post", "publish", "delete", "remove", "erase", "uninstall",
        "buy", "purchase", "checkout", "place order", "book now", "subscribe",
        "submit", "donate", "share now", "confirm"
    )

    fun classify(label: String?): Risk {
        if (label.isNullOrBlank()) return Risk.SAFE
        val l = " ${label.lowercase().trim()} "
        fun hit(words: List<String>) = words.any {
            Regex("(?<![a-z])${Regex.escape(it)}(?![a-z])").containsMatchIn(l)
        }
        return when {
            hit(alwaysWords) -> Risk.ALWAYS_CONFIRM
            hit(riskyWords) -> Risk.RISKY
            else -> Risk.SAFE
        }
    }

    /** Countdown runs for RISKY (unless skipped) and always for ALWAYS_CONFIRM. */
    fun needsCountdown(risk: Risk, skipCountdown: Boolean, countdownSeconds: Int): Boolean =
        countdownSeconds > 0 && (risk == Risk.ALWAYS_CONFIRM ||
            risk == Risk.RISKY && !skipCountdown)
}

/** Offline heuristic decider (Freefall's local decider equivalent). */
object DeciderHeuristic {
    /** Is this utterance plausibly addressed to the agent? */
    fun isForAgent(transcript: String): Boolean {
        val t = transcript.trim().lowercase()
        if (t.length < 2) return false
        val starters = listOf(
            "open", "scroll", "tap", "click", "type", "search", "find", "go",
            "stop", "home", "back", "send", "show", "play", "call", "set",
            "turn", "zoom", "next", "previous", "again", "volume", "press"
        )
        return starters.any { t == it || t.startsWith("$it ") } || t.contains("stardive")
    }

    fun isRisky(label: String?): Boolean = SafetyGate.classify(label) != Risk.SAFE

    /** Done when the goal's key noun appears in a success-looking label. */
    fun looksDone(goal: String, screenLabels: List<String>): Boolean {
        val doneWords = listOf("done", "success", "sent", "saved", "complete", "✓")
        return screenLabels.any { label ->
            doneWords.any { label.lowercase().contains(it) }
        } && goal.isNotBlank()
    }
}

/** Scripted demo model: no key, no network (Freefall Demo equivalent). */
object DemoScript {
    fun linesFor(goal: String): List<String> {
        val g = goal.lowercase()
        return when {
            "scroll" in g -> listOf(
                "say \"Demo: I would scroll down here. Nothing was clicked.\"",
                "scroll down",
                "done \"Demo scroll (simulated in Dry-run, real in Drive)\""
            )
            "calculator" in g || "calculate" in g -> listOf(
                "open \"Calculator\"",
                "say \"Demo: opening Calculator is as far as the script goes. Add a model key for real tasks.\"",
                "done \"Demo finished\""
            )
            else -> listOf(
                "say \"Demo mode: no model key, no network. I heard: ${goal.take(80)}\"",
                "done \"Demo finished — add a provider key in Settings for real tasks\""
            )
        }
    }
}

object ExcludeList {
    fun parse(raw: String): Set<String> =
        raw.split(',', '\n', ';', ' ').map { it.trim().lowercase() }
            .filter { it.isNotBlank() }.toSet()

    fun isExcluded(packageName: String?, raw: String): Boolean {
        if (packageName.isNullOrBlank()) return false
        return packageName.lowercase() in parse(raw)
    }
}

/** Per-app notes: `package = note` lines, sent only for the foreground app. */
object AppNotes {
    fun parse(raw: String): Map<String, String> =
        raw.lineSequence().mapNotNull { line ->
            val idx = line.indexOf('=')
            if (idx <= 0) null
            else line.substring(0, idx).trim().lowercase() to
                line.substring(idx + 1).trim()
        }.filter { it.first.isNotBlank() && it.second.isNotBlank() }.toMap()

    fun noteFor(packageName: String?, raw: String): String? =
        packageName?.lowercase()?.let { parse(raw)[it] }
}

/** One timed session-log event (Freefall "six clocks", Android subset). */
data class SessionEvent(
    val atMillis: Long,
    val phase: String, // observation/inference/dispatch/result/info/error
    val message: String,
    val latencyMs: Long? = null
) {
    fun toJsonLine(): String {
        fun esc(s: String) = s.replace("\\", "\\\\").replace("\"", "\\\"")
            .replace("\n", " ")
        val lat = latencyMs?.let { ",\"latency_ms\":$it" } ?: ""
        return "{\"t\":$atMillis,\"phase\":\"${esc(phase)}\"," +
            "\"message\":\"${esc(message)}\"$lat}"
    }
}

object SessionLogFormat {
    /** Typed text is never logged verbatim — length only. */
    fun redactTyped(actionDescription: String): String {
        val m = Regex("""^Type "(.*)"$""", RegexOption.DOT_MATCHES_ALL)
            .find(actionDescription) ?: return actionDescription
        return "[typed ${m.groupValues[1].length} chars]"
    }

    fun exportJsonl(events: List<SessionEvent>): String =
        events.joinToString("\n") { it.toJsonLine() }

    fun replayTable(events: List<SessionEvent>): String =
        events.joinToString("\n") { e ->
            val lat = e.latencyMs?.let { " (${it}ms)" } ?: ""
            "${e.phase.padEnd(11)} ${e.message}$lat"
        }
}

object ScreenChange {
    /** Stable hash of the element signature; unchanged => skip model round. */
    fun hash(signature: String): Int = signature.hashCode()
    fun changed(previousHash: Int?, signature: String): Boolean =
        previousHash == null || previousHash != hash(signature)
}

/** Visible agent cursor (Freefall companion equivalent). */
enum class CursorPhase { HIDDEN, MOVING, CLICK, SWIPE, TYPING, LONG_PRESS, POINT }

data class CursorState(
    val x: Int = -1,
    val y: Int = -1,
    val phase: CursorPhase = CursorPhase.HIDDEN,
    val label: String = "",
    val trail: List<Pair<Int, Int>> = emptyList(),
    val progress: Float = 0f
) {
    val visible: Boolean get() = phase != CursorPhase.HIDDEN && x >= 0
}

object CursorLogic {
    /** Smoothstep interpolation for cursor movement. */
    fun interpolate(from: Int, to: Int, t: Float): Int {
        val c = t.coerceIn(0f, 1f)
        val eased = c * c * (3 - 2 * c)
        return (from + (to - from) * eased).toInt()
    }

    fun trailPoints(x1: Int, y1: Int, x2: Int, y2: Int, steps: Int = 12): List<Pair<Int, Int>> =
        (0..steps).map { i ->
            val t = i.toFloat() / steps
            interpolate(x1, x2, t) to interpolate(y1, y2, t)
        }

    fun phaseFor(actionName: String, acts: Boolean): CursorPhase = when {
        !acts -> CursorPhase.POINT
        actionName.startsWith("Tap") -> CursorPhase.CLICK
        actionName.startsWith("Long") -> CursorPhase.LONG_PRESS
        actionName.startsWith("Swipe") || actionName.startsWith("Scroll") -> CursorPhase.SWIPE
        actionName.startsWith("Type") || actionName.startsWith("[typed") -> CursorPhase.TYPING
        else -> CursorPhase.MOVING
    }
}


/** Cursor/companion styles (v1.3.1). Robot and Web Hero are original
 *  characters drawn programmatically in OverlayService — no third-party
 *  artwork, logos or emblems are bundled. */
enum class CursorStyle(val id: String, val label: String) {
    ROBOT("robot", "Robot"),
    WEB_HERO("web_hero", "Web Hero"),
    HOODED_MONARCH("hooded_monarch", "Hooded Monarch"),
    TEARDROP("teardrop", "Teardrop"),
    DOT("dot", "Dot");
    companion object {
        fun fromId(id: String?): CursorStyle =
            entries.firstOrNull { it.id == id } ?: ROBOT
    }
}

/** Character cursor height. Small is the default: cursor-scale,
 *  not mascot-scale (v1.3.3, after on-device feedback). */
enum class CursorSize(val id: String, val label: String, val dp: Int) {
    SMALL("small", "Small", 44),
    MEDIUM("medium", "Medium", 64),
    LARGE("large", "Large", 96);
    companion object {
        fun fromId(id: String?): CursorSize =
            entries.firstOrNull { it.id == id } ?: SMALL
    }
}

/** Pose shown by the Robot / Web Hero companion for each agent state. */
enum class CompanionPose {
    IDLE, LISTENING, THINKING, WORKING, SCROLLING,
    TYPING, PAUSED, ERROR, DONE, CONFIRM
}

object CompanionLogic {
    fun poseFor(
        phase: CursorPhase,
        countdown: Int = 0,
        listening: Boolean = false,
        running: Boolean = false,
        thinking: Boolean = false,
        paused: Boolean = false,
        hasError: Boolean = false,
        done: Boolean = false
    ): CompanionPose = when {
        countdown > 0 -> CompanionPose.CONFIRM
        hasError && !running -> CompanionPose.ERROR
        done && !running -> CompanionPose.DONE
        paused -> CompanionPose.PAUSED
        phase == CursorPhase.TYPING -> CompanionPose.TYPING
        phase == CursorPhase.SWIPE -> CompanionPose.SCROLLING
        phase == CursorPhase.CLICK || phase == CursorPhase.POINT ||
            phase == CursorPhase.MOVING || phase == CursorPhase.LONG_PRESS ->
            CompanionPose.WORKING
        thinking -> CompanionPose.THINKING
        listening -> CompanionPose.LISTENING
        running -> CompanionPose.WORKING
        else -> CompanionPose.IDLE
    }

    /** Character styles stay on screen for the whole session (like a
     *  companion); teardrop/dot only appear while acting. */
    fun showsCompanionWhenIdle(style: CursorStyle): Boolean =
        style == CursorStyle.ROBOT || style == CursorStyle.WEB_HERO ||
            style == CursorStyle.HOODED_MONARCH

    /** Personal sticker pack folder under assets/cursors/, or null.
     *  The pack is gitignored and absent from public builds, which
     *  fall back to the drawn original characters. */
    fun stickerAssetDir(style: CursorStyle): String? = when (style) {
        CursorStyle.ROBOT -> "robot"
        CursorStyle.WEB_HERO -> "webhero"
        CursorStyle.HOODED_MONARCH -> "monarch"
        else -> null
    }

    /** 3x3 sticker-sheet pose index for a state: 0 pointing,
     *  1 jump/energy, 2 thumbs-up, 3 pointing, 4 crouch, 5 palm,
     *  6 fly, 7 sitting, 8 fists. */
    fun stickerPoseIndex(pose: CompanionPose): Int = when (pose) {
        CompanionPose.WORKING -> 0
        CompanionPose.SCROLLING -> 6
        CompanionPose.TYPING -> 1
        CompanionPose.DONE -> 2
        CompanionPose.THINKING -> 4
        CompanionPose.LISTENING -> 5
        CompanionPose.CONFIRM -> 5
        CompanionPose.PAUSED -> 7
        CompanionPose.ERROR -> 8
        CompanionPose.IDLE -> 2
    }
}

/** Background-survival + default-assistant pure logic. */
object LifecycleLogic {
    fun shouldRestartAfterTaskRemoved(sessionActive: Boolean, running: Boolean): Boolean =
        sessionActive || running

    fun exitReasonLabel(reason: Int): String = when (reason) {
        1 -> "exit self"
        2 -> "signaled"
        3 -> "low memory"
        4 -> "crash"
        5 -> "native crash"
        6 -> "ANR"
        7 -> "initialization failure"
        8 -> "permission change"
        9 -> "excessive resource use"
        10 -> "user requested"
        11 -> "user stopped (force-stop / swipe kill)"
        12 -> "dependency died"
        13 -> "other"
        14 -> "freezer"
        else -> "unknown ($reason)"
    }

    fun assistantStatusLabel(isDefault: Boolean, roleAvailable: Boolean): String = when {
        isDefault -> "Stardive is your default assistant ✓"
        roleAvailable -> "Not default yet — tap Set as default assistant"
        else -> "Assistant role unavailable on this Android version"
    }
}
