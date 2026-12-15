package com.teleflip.app.browser

/**
 * Edge-glow choice for the in-app browser, kept
 * pure so the effective-value and wording rules
 * are unit-testable without a WebView.
 *
 * The value selects the WebView's over-scroll
 * mode ([android.view.View.setOverScrollMode]):
 * whether the glow shows at the top and bottom
 * edges when a page is scrolled past its end.
 * On is the platform default TeleFlip has always
 * shipped, so existing installs see no change;
 * turning it off removes a flashing edge effect
 * on a small flip-phone screen while reading by
 * D-pad, at the cost of the at-the-end cue — the
 * reader's choice rather than a new default. A
 * mini-app session always keeps it on whatever
 * the stored choice says, so a mini app keeps
 * the exact appearance it shipped with.
 */
object BrowserEdgeGlow {
    /** The value this session actually renders with. */
    fun effective(
        storedEnabled: Boolean,
        allowEdgeGlowToggle: Boolean,
    ): Boolean = if (allowEdgeGlowToggle) storedEnabled else true

    /** Menu label carrying the current choice. */
    fun menuLabel(enabled: Boolean): String = if (enabled) "🌟 Edge glow: On" else "🌟 Edge glow: Off"

    /** Plain-language announcement after a change. */
    fun announcement(enabled: Boolean): String =
        if (enabled) {
            "Edge glow on — page ends glow when scrolled past"
        } else {
            "Edge glow off — page ends stay plain"
        }
}
