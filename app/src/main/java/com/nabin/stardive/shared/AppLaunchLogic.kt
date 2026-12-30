package com.nabin.stardive.shared

import java.net.URLEncoder

/**
 * Pure logic for opening apps reliably (v1.3.9).
 *
 * Before this, openAppByName matched a launcher label and returned
 * startActivity "success" without checking anything came to the
 * foreground — on HyperOS a background pop-up block silently eats
 * the launch and the agent then waits on a screen that never
 * changed. Now: known package names are tried first via
 * getLaunchIntentForPackage, then the label query, then (YouTube
 * search only) a web fallback; every launch is verified by polling
 * the foreground package, retried once, and failures surface a
 * plain message naming the HyperOS permission to check.
 *
 * Also parses compound commands locally — "open YouTube and search
 * for free fire" opens YouTube (straight into its search results)
 * immediately instead of spending a model round just to open it.
 */
object AppLaunchLogic {

    /** Normalised app name -> candidate packages, best first. */
    private val KNOWN: Map<String, List<String>> = mapOf(
        "youtube" to listOf("com.google.android.youtube"),
        "you tube" to listOf("com.google.android.youtube"),
        "whatsapp" to listOf("com.whatsapp", "com.whatsapp.w4b"),
        "whats app" to listOf("com.whatsapp", "com.whatsapp.w4b"),
        "chrome" to listOf("com.android.chrome"),
        "google chrome" to listOf("com.android.chrome"),
        "browser" to listOf("com.android.chrome", "com.mi.globalbrowser"),
        "gmail" to listOf("com.google.android.gm"),
        "mail" to listOf("com.google.android.gm"),
        "email" to listOf("com.google.android.gm"),
        "maps" to listOf("com.google.android.apps.maps"),
        "google maps" to listOf("com.google.android.apps.maps"),
        "play store" to listOf("com.android.vending"),
        "google play store" to listOf("com.android.vending"),
        "google play" to listOf("com.android.vending"),
        "playstore" to listOf("com.android.vending"),
        "settings" to listOf("com.android.settings"),
        "camera" to listOf(
            "com.android.camera", "com.miui.camera",
            "com.google.android.GoogleCamera", "org.codeaurora.snapcam"
        ),
        "calculator" to listOf(
            "com.google.android.calculator", "com.miui.calculator",
            "com.android.calculator2"
        ),
        "phone" to listOf("com.google.android.dialer", "com.android.contacts"),
        "dialer" to listOf("com.google.android.dialer", "com.android.contacts"),
        "messages" to listOf(
            "com.google.android.apps.messaging", "com.android.mms"
        ),
        "photos" to listOf("com.google.android.apps.photos"),
        "google photos" to listOf("com.google.android.apps.photos"),
        "gallery" to listOf(
            "com.miui.gallery", "com.google.android.apps.photos"
        ),
        "clock" to listOf(
            "com.google.android.deskclock", "com.android.deskclock"
        ),
        "calendar" to listOf(
            "com.google.android.calendar", "com.android.calendar"
        ),
        "files" to listOf(
            "com.google.android.documentsui", "com.mi.android.globalFileexplorer"
        ),
        "file manager" to listOf(
            "com.mi.android.globalFileexplorer", "com.google.android.documentsui"
        ),
        "drive" to listOf("com.google.android.apps.docs"),
        "google drive" to listOf("com.google.android.apps.docs"),
        "docs" to listOf("com.google.android.apps.docs.editors.docs"),
        "sheets" to listOf("com.google.android.apps.docs.editors.sheets"),
        "meet" to listOf("com.google.android.apps.meetings"),
        "google meet" to listOf("com.google.android.apps.meetings"),
        "spotify" to listOf("com.spotify.music"),
        "instagram" to listOf("com.instagram.android"),
        "facebook" to listOf("com.facebook.katana"),
        "messenger" to listOf("com.facebook.orca"),
        "telegram" to listOf("org.telegram.messenger"),
        "tiktok" to listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"),
        "tik tok" to listOf("com.zhiliaoapp.musically", "com.ss.android.ugc.trill"),
        "netflix" to listOf("com.netflix.mediaclient"),
        "zoom" to listOf("us.zoom.videomeetings"),
        "twitter" to listOf("com.twitter.android"),
        "x" to listOf("com.twitter.android"),
        "snapchat" to listOf("com.snapchat.android"),
        "viber" to listOf("com.viber.voip"),
        "imo" to listOf("com.imo.android.imoim"),
        "daraz" to listOf("com.daraz.android"),
        "esewa" to listOf("com.f1soft.esewa"),
        "khalti" to listOf("com.khalti")
    )

    private val DISPLAY: Map<String, String> = mapOf(
        "youtube" to "YouTube", "you tube" to "YouTube",
        "whatsapp" to "WhatsApp", "whats app" to "WhatsApp",
        "chrome" to "Chrome", "google chrome" to "Chrome",
        "gmail" to "Gmail", "maps" to "Maps", "google maps" to "Google Maps",
        "play store" to "Play Store", "google play store" to "Play Store",
        "google play" to "Play Store", "playstore" to "Play Store",
        "settings" to "Settings", "camera" to "Camera",
        "calculator" to "Calculator", "spotify" to "Spotify",
        "instagram" to "Instagram", "facebook" to "Facebook",
        "messenger" to "Messenger", "telegram" to "Telegram",
        "tiktok" to "TikTok", "tik tok" to "TikTok",
        "netflix" to "Netflix", "daraz" to "Daraz",
        "esewa" to "eSewa", "khalti" to "Khalti"
    )

    /**
     * "the YouTube app" -> "youtube", but "whats app" stays
     * "whats app" (it is the name, not a suffix).
     */
    fun normalise(name: String): String {
        val raw = name.lowercase()
            .replace(Regex("[^\\p{L}\\p{N} ]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
            .removePrefix("the ")
            .trim()
        if (raw in KNOWN || raw in DISPLAY) return raw
        return raw.removeSuffix(" app").trim()
    }

    /** Candidate packages for a spoken/typed app name, best first. */
    fun candidatesFor(name: String): List<String> =
        KNOWN[normalise(name)].orEmpty()

    fun isKnown(name: String): Boolean = candidatesFor(name).isNotEmpty()

    fun isYouTube(name: String): Boolean =
        "com.google.android.youtube" in candidatesFor(name)

    /** Human name for messages: "YouTube", else the name title-cased. */
    fun displayName(name: String): String =
        DISPLAY[normalise(name)]
            ?: normalise(name).split(" ")
                .joinToString(" ") { it.replaceFirstChar { c -> c.uppercase() } }
                .ifBlank { name.trim() }

    data class OpenSearch(val appName: String, val query: String)

    private val openAndSearch = Regex(
        "^open\\s+(.+?)\\s+(?:and|then)\\s+" +
            "(?:search|find|look|play)(?:\\s+for)?\\s+(.+)$",
        RegexOption.IGNORE_CASE
    )
    private val searchOnApp = Regex(
        "^search(?:\\s+for)?\\s+(.+?)\\s+(?:on|in)\\s+(.+)$",
        RegexOption.IGNORE_CASE
    )

    /**
     * "open YouTube and search for free fire" -> OpenSearch(YouTube,
     * free fire). Also "search free fire on YouTube" and
     * "open YouTube and play free fire" (play = search for it).
     * Returns null for anything else, so ordinary commands still go
     * to the model. The app part must be a known app or a short
     * name (<= 3 words) so a long sentence is never misread.
     */
    fun parseOpenSearch(utterance: String): OpenSearch? {
        val text = utterance.trim().trimEnd('.', '!', '?')
        openAndSearch.matchEntire(text)?.let { m ->
            val app = m.groupValues[1].trim()
            val query = m.groupValues[2].trim()
            if (query.isNotBlank() && (isKnown(app) || app.split(" ").size <= 3)) {
                return OpenSearch(displayName(app), query)
            }
            return null
        }
        searchOnApp.matchEntire(text)?.let { m ->
            val query = m.groupValues[1].trim()
            val app = m.groupValues[2].trim()
            // Only when the trailing name is a known app, so
            // "search for hotels in pokhara" stays a model task.
            if (query.isNotBlank() && isKnown(app)) {
                return OpenSearch(displayName(app), query)
            }
        }
        return null
    }

    /** YouTube search-results URL (app deep link + web fallback). */
    fun youtubeSearchUrl(query: String): String =
        "https://www.youtube.com/results?search_query=" +
            URLEncoder.encode(query.trim(), "UTF-8")

    /** Is [foreground] one of the packages we meant to open? */
    fun isForeground(expected: Collection<String>, foreground: String?): Boolean =
        foreground != null && foreground in expected

    /**
     * Plain failure message. HyperOS silently blocks background
     * pop-up launches, which is the usual reason a verified launch
     * never reaches the foreground on a Redmi.
     */
    fun failureMessage(appName: String): String =
        "Couldn't open ${displayName(appName)} — check HyperOS " +
            "background pop-up permission (Settings → Apps → Stardive → " +
            "Other permissions → Display pop-up windows while running " +
            "in background), then try again."

    fun notFoundMessage(appName: String): String =
        "Couldn't find an app called ${displayName(appName)} on this phone."
}

/**
 * Pure timing rules for the command watchdog (v1.3.9): a command
 * with no progress — no action executed, no provider chunk, no
 * state change — for 30s is cancelled gracefully instead of leaving
 * the mic/border up indefinitely (the old provider watchdog was
 * 75s). A single provider round is capped at 45s even if chunks
 * keep arriving without a complete action.
 */
object WatchdogLogic {
    const val INACTIVITY_TIMEOUT_MS: Long = 30_000L
    const val PROVIDER_ROUND_TIMEOUT_MS: Long = 45_000L

    fun isStale(lastProgressMs: Long, nowMs: Long,
                timeoutMs: Long = INACTIVITY_TIMEOUT_MS): Boolean =
        nowMs - lastProgressMs >= timeoutMs

    fun millisUntilStale(lastProgressMs: Long, nowMs: Long,
                         timeoutMs: Long = INACTIVITY_TIMEOUT_MS): Long =
        (timeoutMs - (nowMs - lastProgressMs)).coerceAtLeast(0L)

    const val TIMEOUT_MESSAGE: String =
        "That took too long with no progress, so I stopped it. " +
            "Say it again to retry."
}
