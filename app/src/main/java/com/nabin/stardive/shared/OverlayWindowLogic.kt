package com.nabin.stardive.shared

/**
 * Pure window-parameter logic for every overlay window (v1.3.9).
 *
 * Root cause of the v1.3.8 black-screen-recording bug: the rainbow
 * border is a full-screen (MATCH_PARENT x MATCH_PARENT) window and it
 * carried FLAG_SECURE. On the device its centre is transparent (only
 * the edge stroke is drawn), but screen recording / screenshots
 * replace the *entire* secure layer with opaque black — so a 38s
 * recording showed a black screen with the mic on, and the cursor /
 * subtitle (also FLAG_SECURE) were invisible in the recording too.
 *
 * Fix: NO overlay window is FLAG_SECURE any more. Trade-off: the
 * border / cursor / subtitle / highlight can now appear in
 * screenshots. That includes the accessibility screenshot sent to
 * the model, so AgentController briefly hides those four windows
 * (AgentUiState.overlaysHiddenForScreenshot) while capturing, then
 * restores them. The pill was never secure and stays visible
 * throughout, including during capture.
 *
 * Flag/format values mirror the Android constants
 * (WindowManager.LayoutParams / PixelFormat) as plain ints so this
 * stays Android-free and unit-testable on the JVM; OverlayService
 * feeds them straight into LayoutParams.
 */
object OverlayWindowLogic {

    // WindowManager.LayoutParams flag values.
    const val FLAG_NOT_FOCUSABLE = 0x00000008
    const val FLAG_NOT_TOUCHABLE = 0x00000010
    const val FLAG_LAYOUT_IN_SCREEN = 0x00000100
    const val FLAG_LAYOUT_NO_LIMITS = 0x00000200

    /** WindowManager.LayoutParams.FLAG_SECURE — must never be set. */
    const val FLAG_SECURE = 0x00002000

    const val MATCH_PARENT = -1
    const val WRAP_CONTENT = -2

    /** PixelFormat.TRANSLUCENT. */
    const val FORMAT_TRANSLUCENT = -3

    enum class Kind { PILL, BORDER, CURSOR, SUBTITLE, HIGHLIGHT }

    data class Spec(
        val kind: Kind,
        val width: Int,
        val height: Int,
        val flags: Int,
        val format: Int = FORMAT_TRANSLUCENT,
        val alpha: Float = 1f,
        /** True when the view itself must have a transparent background. */
        val transparentBackground: Boolean = true
    ) {
        /** Derived, never stored: secure windows are the bug. */
        val secure: Boolean get() = flags and FLAG_SECURE != 0
        val touchable: Boolean get() = flags and FLAG_NOT_TOUCHABLE == 0
    }

    /**
     * Window spec for [kind]. [width]/[height] are the caller's
     * measured size for sized windows (cursor, subtitle, highlight);
     * pill and border ignore them and use their fixed extents.
     */
    fun spec(kind: Kind, width: Int = 0, height: Int = 0): Spec = when (kind) {
        // The pill is the only touchable overlay (drag, Stop, Cancel).
        Kind.PILL -> Spec(
            kind, MATCH_PARENT, WRAP_CONTENT,
            FLAG_NOT_FOCUSABLE or FLAG_LAYOUT_IN_SCREEN,
            // The capsule drawable is the pill's own background; the
            // window around it is translucent via the pixel format.
            transparentBackground = false
        )
        // Full-screen edge glow: transparent centre, never blocks a
        // tap, never secure (see class doc — that was the bug).
        Kind.BORDER -> Spec(
            kind, MATCH_PARENT, MATCH_PARENT,
            FLAG_NOT_FOCUSABLE or FLAG_NOT_TOUCHABLE or
                FLAG_LAYOUT_IN_SCREEN or FLAG_LAYOUT_NO_LIMITS
        )
        Kind.CURSOR, Kind.SUBTITLE, Kind.HIGHLIGHT -> Spec(
            kind, width, height,
            FLAG_NOT_FOCUSABLE or FLAG_NOT_TOUCHABLE or FLAG_LAYOUT_IN_SCREEN
        )
    }

    /** Every overlay kind, for tests that sweep all windows. */
    val ALL_KINDS: List<Kind> = Kind.entries
}
