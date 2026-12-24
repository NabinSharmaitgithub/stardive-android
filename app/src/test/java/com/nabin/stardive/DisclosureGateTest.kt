package com.nabin.stardive

import com.nabin.stardive.shared.DisclosureGate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DisclosureGateTest {
    @Test fun firstTimeShowsDisclosureBeforeSettings() {
        assertEquals(
            DisclosureGate.NextStep.SHOW_DISCLOSURE,
            DisclosureGate.nextStep(acceptedVersion = 0, serviceAlreadyEnabled = false)
        )
        assertFalse(DisclosureGate.canOpenSettings(0))
    }

    @Test fun afterConsentOpensSettingsDirectly() {
        assertEquals(
            DisclosureGate.NextStep.OPEN_ACCESSIBILITY_SETTINGS,
            DisclosureGate.nextStep(
                acceptedVersion = DisclosureGate.CURRENT_VERSION,
                serviceAlreadyEnabled = false
            )
        )
        assertTrue(DisclosureGate.canOpenSettings(DisclosureGate.CURRENT_VERSION))
    }

    @Test fun staleConsentVersionReprompts() {
        // A future disclosure bump must re-prompt older acceptances.
        assertFalse(DisclosureGate.canOpenSettings(DisclosureGate.CURRENT_VERSION - 1))
    }

    @Test fun alreadyEnabledServiceDoesNotBlockSettings() {
        assertEquals(
            DisclosureGate.NextStep.OPEN_ACCESSIBILITY_SETTINGS,
            DisclosureGate.nextStep(acceptedVersion = 0, serviceAlreadyEnabled = true)
        )
    }
}
