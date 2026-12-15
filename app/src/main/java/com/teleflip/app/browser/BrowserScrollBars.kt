package com.teleflip.app.browser

/**
 * Scroll-bar choice for the in-app browser, kept
 * pure so the effective-value and wording rules
 * are unit-testable without a WebView.
 *
 * The value selects the WebView's vertical and
 * horizontal scroll bars
 * ([android.view.View.setVerticalScrollBarEnabled]
 * and its horizontal twin): whether the thin
 * position indicators show while a page scrolls.
 * On is the platform default TeleFlip has always
 * shipped, so existing installs see no change;
 * turning them off gives the page the full width
 * of a small flip-phone screen and one less
 * moving edge while reading by D-pad, at the
 * cost of the at-a-glance position cue — the
 * reader's choice rather than a new default. A
 * mini-app session always keeps them on whatever
 * the stored choice says, so a mini app keeps
 * the exact appearance it shipped with.
 */
object BrowserScrollBars {
    /** The value this session actually renders with. */
    fun effective(
        storedEnabled: Boolean,
        allowScrollBarsToggle: Boolean,
    ): Boolean = if (allowScrollBarsToggle) storedEnabled else true

    /** Menu label carrying the current choice. */
    fun menuLabel(enabled: Boolean): String = if (enabled) "↕️ Scroll bars: On" else "↕️ Scroll bars: Off"

    /** Plain-language announcement after a change. */
    fun announcement(enabled: Boolean): String =
        if (enabled) {
            "Scroll bars on — page position shows while scrolling"
        } else {
            "Scroll bars off — pages use the full screen width"
        }
}
