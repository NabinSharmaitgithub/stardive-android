package com.nabin.stardive

import com.nabin.stardive.shared.AccessibilityHealthLogic
import com.nabin.stardive.shared.AccessibilityHealthSnapshot
import com.nabin.stardive.shared.AccessibilityHealthState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AccessibilityHealthTest {
    private val pkg = "com.nabin.stardive"
    private val cls = "com.nabin.stardive.core.runnerclient.StardiveAccessibilityService"

    @Test fun toggleParsing() {
        assertTrue(AccessibilityHealthLogic.isToggleOn("$pkg/$cls", pkg, cls))
        assertTrue(AccessibilityHealthLogic.isToggleOn(
            "$pkg/.core.runnerclient.StardiveAccessibilityService", pkg, cls))
        assertTrue(AccessibilityHealthLogic.isToggleOn(
            "com.other/com.other.Service:$pkg/$cls", pkg, cls))
        assertFalse(AccessibilityHealthLogic.isToggleOn(null, pkg, cls))
        assertFalse(AccessibilityHealthLogic.isToggleOn("", pkg, cls))
        assertFalse(AccessibilityHealthLogic.isToggleOn(
            "com.other/com.other.Service", pkg, cls))
        assertFalse(AccessibilityHealthLogic.isToggleOn(
            "$pkg/com.nabin.stardive.OtherService", pkg, cls))
    }

    @Test fun threeStates() {
        assertEquals(AccessibilityHealthState.RUNNING,
            AccessibilityHealthLogic.state(toggleOn = true, instanceAlive = true))
        assertEquals(AccessibilityHealthState.RUNNING,
            AccessibilityHealthLogic.state(toggleOn = false, instanceAlive = true))
        assertEquals(AccessibilityHealthState.ON_NOT_RUNNING,
            AccessibilityHealthLogic.state(toggleOn = true, instanceAlive = false))
        assertEquals(AccessibilityHealthState.OFF,
            AccessibilityHealthLogic.state(toggleOn = false, instanceAlive = false))
    }

    @Test fun labelsNeverSayAllowWhenToggleOn() {
        val label = AccessibilityHealthLogic.label(
            AccessibilityHealthState.ON_NOT_RUNNING)
        assertTrue(label.contains("toggle is ON"))
        assertTrue(AccessibilityHealthLogic.guidance(
            AccessibilityHealthState.ON_NOT_RUNNING).contains("malfunctioning"))
        assertTrue(AccessibilityHealthLogic.guidance(
            AccessibilityHealthState.OFF).contains("restricted settings"))
    }

    @Test fun snapshotDescribe() {
        val now = 1_000_000L
        val snap = AccessibilityHealthSnapshot(
            lastEvent = "connected", lastEventAt = now - 5_000,
            connectedAt = now - 65_000, heartbeatAt = now - 2_000)
        val text = snap.describe(now)
        assertTrue(text.contains("connected"))
        assertTrue(text.contains("5s ago"))
        assertTrue(text.contains("1m ago"))
        assertTrue(AccessibilityHealthSnapshot().describe(now).contains("never"))
    }
}
