package com.nabin.stardive.shared

/**
 * Prominent-disclosure gating for the Accessibility Service, per Google
 * Play's Accessibility API policy: before the user is directed to enable
 * the service, the app must disclose what data it accesses and how it is
 * used, and obtain explicit consent. Pure logic so it is unit-testable.
 *
 * Stardive is a voice agent, not a disability tool: it does not set
 * isAccessibilityTool and makes no such claim.
 */
object DisclosureGate {
    /** Bump when the disclosure text materially changes to re-prompt. */
    const val CURRENT_VERSION = 1

    enum class NextStep { SHOW_DISCLOSURE, OPEN_ACCESSIBILITY_SETTINGS }

    fun nextStep(acceptedVersion: Int, serviceAlreadyEnabled: Boolean): NextStep =
        if (acceptedVersion >= CURRENT_VERSION || serviceAlreadyEnabled) {
            // Already consented (or the user enabled it themselves in
            // system Settings): going to Settings again needs no prompt.
            NextStep.OPEN_ACCESSIBILITY_SETTINGS
        } else {
            NextStep.SHOW_DISCLOSURE
        }

    fun canOpenSettings(acceptedVersion: Int): Boolean =
        acceptedVersion >= CURRENT_VERSION
}
