package com.nabin.stardive

import com.nabin.stardive.shared.AgentMode
import com.nabin.stardive.shared.AgentUiState
import com.nabin.stardive.shared.AppLaunchLogic
import com.nabin.stardive.shared.OverlayWindowLogic
import com.nabin.stardive.shared.RainbowBorderLogic
import com.nabin.stardive.shared.SubtitleLogic
import com.nabin.stardive.shared.WatchdogLogic
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * v1.3.9: black-recording overlay fix, verified app launch,
 * compound open+search parsing, 30s inactivity watchdog.
 */
class OverlayLaunchWatchdogTest {

    // ---- Overlay windows: nothing secure, border transparent ----

    @Test fun noOverlayWindowIsSecure() {
        for (kind in OverlayWindowLogic.ALL_KINDS) {
            val spec = OverlayWindowLogic.spec(kind, 200, 100)
            assertFalse("$kind must not be FLAG_SECURE", spec.secure)
            assertEquals(0, spec.flags and OverlayWindowLogic.FLAG_SECURE)
            assertEquals(OverlayWindowLogic.FORMAT_TRANSLUCENT, spec.format)
            assertEquals(1f, spec.alpha, 0.001f)
        }
    }

    @Test fun borderIsFullscreenTransparentNonTouchable() {
        val spec = OverlayWindowLogic.spec(OverlayWindowLogic.Kind.BORDER)
        assertEquals(OverlayWindowLogic.MATCH_PARENT, spec.width)
        assertEquals(OverlayWindowLogic.MATCH_PARENT, spec.height)
        assertFalse(spec.touchable)
        assertTrue(spec.transparentBackground)
        assertTrue(spec.flags and OverlayWindowLogic.FLAG_NOT_FOCUSABLE != 0)
        assertTrue(spec.flags and OverlayWindowLogic.FLAG_LAYOUT_IN_SCREEN != 0)
        assertTrue(spec.flags and OverlayWindowLogic.FLAG_LAYOUT_NO_LIMITS != 0)
    }

    @Test fun pillIsTheOnlyTouchableOverlay() {
        assertTrue(OverlayWindowLogic.spec(
            OverlayWindowLogic.Kind.PILL).touchable)
        for (kind in listOf(OverlayWindowLogic.Kind.BORDER,
            OverlayWindowLogic.Kind.CURSOR,
            OverlayWindowLogic.Kind.SUBTITLE,
            OverlayWindowLogic.Kind.HIGHLIGHT)) {
            val spec = OverlayWindowLogic.spec(kind, 120, 80)
            assertFalse("$kind must not block touches", spec.touchable)
            assertTrue("$kind background transparent",
                spec.transparentBackground)
        }
        val cursor = OverlayWindowLogic.spec(
            OverlayWindowLogic.Kind.CURSOR, 660, 660)
        assertEquals(660, cursor.width)
        assertEquals(660, cursor.height)
    }

    @Test fun borderAndSubtitleHideForScreenshotAndWatchdog() {
        val active = AgentUiState(running = true, doing = "Thinking…",
            heard = "open YouTube and search for free fire")
        assertTrue(RainbowBorderLogic.isVisible(active))
        assertFalse(RainbowBorderLogic.isVisible(
            active.copy(overlaysHiddenForScreenshot = true)))
        assertFalse(RainbowBorderLogic.isVisible(
            active.copy(agentOverlaySuppressed = true)))
        assertEquals("", SubtitleLogic.textFor(
            active.copy(overlaysHiddenForScreenshot = true)))
        assertEquals("", SubtitleLogic.textFor(
            active.copy(agentOverlaySuppressed = true)))
    }

    @Test fun subtitleShowsCommandWhileThinking() {
        assertEquals(
            "“open YouTube and search for free fire” — Thinking…",
            SubtitleLogic.textFor(AgentUiState(
                running = true, doing = "Thinking…",
                heard = "open YouTube and search for free fire")))
    }

    // ---- Known packages / display names ----

    @Test fun knownPackageMap() {
        assertEquals(listOf("com.google.android.youtube"),
            AppLaunchLogic.candidatesFor("YouTube"))
        assertEquals("com.whatsapp",
            AppLaunchLogic.candidatesFor("whats app").first())
        assertEquals(listOf("com.android.chrome"),
            AppLaunchLogic.candidatesFor("Google Chrome"))
        assertEquals(listOf("com.google.android.gm"),
            AppLaunchLogic.candidatesFor("Gmail"))
        assertEquals(listOf("com.google.android.apps.maps"),
            AppLaunchLogic.candidatesFor("Maps"))
        assertEquals(listOf("com.android.vending"),
            AppLaunchLogic.candidatesFor("Play Store"))
        assertEquals(listOf("com.android.settings"),
            AppLaunchLogic.candidatesFor("the Settings app"))
        assertTrue(AppLaunchLogic.candidatesFor("Camera")
            .contains("com.miui.camera"))
        assertTrue(AppLaunchLogic.candidatesFor("Calculator")
            .contains("com.miui.calculator"))
        assertTrue(AppLaunchLogic.candidatesFor("Calculator")
            .contains("com.google.android.calculator"))
        assertTrue(AppLaunchLogic.candidatesFor("Some Random App").isEmpty())
        assertTrue(AppLaunchLogic.isYouTube("you tube"))
        assertFalse(AppLaunchLogic.isYouTube("chrome"))
    }

    @Test fun displayNamesAndFailureMessage() {
        assertEquals("YouTube", AppLaunchLogic.displayName("youtube"))
        assertEquals("WhatsApp", AppLaunchLogic.displayName("whatsapp"))
        assertEquals("Play Store", AppLaunchLogic.displayName("play store"))
        val msg = AppLaunchLogic.failureMessage("youtube")
        assertTrue(msg.startsWith("Couldn't open YouTube"))
        assertTrue(msg.contains("HyperOS"))
        assertTrue(msg.contains("Display pop-up windows"))
    }

    // ---- Compound open + search parsing ----

    @Test fun parsesOpenYouTubeAndSearch() {
        val parsed = AppLaunchLogic.parseOpenSearch(
            "open YouTube and search for free fire")
        assertEquals("YouTube", parsed?.appName)
        assertEquals("free fire", parsed?.query)
        assertEquals("free fire", AppLaunchLogic.parseOpenSearch(
            "Open youtube and search free fire")?.query)
        assertEquals("lofi beats", AppLaunchLogic.parseOpenSearch(
            "open YouTube and play lofi beats")?.query)
        assertEquals("free fire", AppLaunchLogic.parseOpenSearch(
            "search for free fire on YouTube")?.query)
        assertEquals("YouTube", AppLaunchLogic.parseOpenSearch(
            "search free fire on youtube")?.appName)
        assertEquals("wedding playlist", AppLaunchLogic.parseOpenSearch(
            "open Spotify and search wedding playlist")?.query)
    }

    @Test fun doesNotMisparseOrdinaryCommands() {
        assertNull(AppLaunchLogic.parseOpenSearch("open YouTube"))
        assertNull(AppLaunchLogic.parseOpenSearch(
            "search for hotels in pokhara"))
        assertNull(AppLaunchLogic.parseOpenSearch(
            "open WhatsApp and send a message to mom"))
        assertNull(AppLaunchLogic.parseOpenSearch("scroll down"))
        assertNull(AppLaunchLogic.parseOpenSearch(
            "open the very long named thing over there and search for x"))
    }

    @Test fun youtubeSearchUrlEncodesQuery() {
        assertEquals(
            "https://www.youtube.com/results?search_query=free+fire",
            AppLaunchLogic.youtubeSearchUrl("free fire"))
        assertTrue(AppLaunchLogic.youtubeSearchUrl("a&b")
            .endsWith("a%26b"))
    }

    @Test fun foregroundVerification() {
        assertTrue(AppLaunchLogic.isForeground(
            setOf("com.google.android.youtube"),
            "com.google.android.youtube"))
        assertFalse(AppLaunchLogic.isForeground(
            setOf("com.google.android.youtube"), "com.nabin.stardive"))
        assertFalse(AppLaunchLogic.isForeground(
            setOf("com.google.android.youtube"), null))
    }

    // ---- Watchdog timing ----

    @Test fun watchdogFiresAfter30sWithoutProgress() {
        assertEquals(30_000L, WatchdogLogic.INACTIVITY_TIMEOUT_MS)
        assertEquals(45_000L, WatchdogLogic.PROVIDER_ROUND_TIMEOUT_MS)
        val t0 = 1_000_000L
        assertFalse(WatchdogLogic.isStale(t0, t0 + 29_999))
        assertTrue(WatchdogLogic.isStale(t0, t0 + 30_000))
        assertTrue(WatchdogLogic.isStale(t0, t0 + 38_000))
        // Progress resets the clock.
        assertFalse(WatchdogLogic.isStale(t0 + 25_000, t0 + 38_000))
        assertEquals(5_000L, WatchdogLogic.millisUntilStale(t0, t0 + 25_000))
        assertEquals(0L, WatchdogLogic.millisUntilStale(t0, t0 + 60_000))
        assertTrue(WatchdogLogic.TIMEOUT_MESSAGE.contains("no progress"))
    }

    // ---- Background mode acts like Drive ----

    @Test fun backgroundModeActs() {
        assertTrue(AgentMode.BACKGROUND.acts)
        assertTrue(AgentMode.DRIVE.acts)
        assertFalse(AgentMode.DRY_RUN.acts)
        assertFalse(AgentMode.GUIDE.acts)
    }
}
