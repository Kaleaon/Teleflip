package com.teleflip.app.browser

/**
 * Scroll-bar fading choice for the in-app
 * browser, kept pure so the effective-value and
 * wording rules are unit-testable without a
 * WebView.
 *
 * The value selects whether the WebView's scroll
 * bars fade away when the page is not scrolling
 * ([android.view.View.setScrollbarFadingEnabled]).
 * Fading is the platform default TeleFlip has
 * always shipped, so existing installs see no
 * change; turning fading off keeps the bars
 * always visible, so a D-pad reader can see the
 * reading position at a glance on a narrow
 * flip-phone screen without scrolling first — the
 * reader's choice rather than a new default. A
 * mini-app session always keeps fading on
 * whatever the stored choice says, so a mini app
 * keeps the exact appearance it shipped with.
 */
object BrowserScrollBarFading {
    /** The value this session actually renders with. */
    fun effective(
        storedEnabled: Boolean,
        allowFadingToggle: Boolean,
    ): Boolean = if (allowFadingToggle) storedEnabled else true

    /** Menu label carrying the current choice. */
    fun menuLabel(enabled: Boolean): String = if (enabled) "📜 Scroll bar fading: On" else "📜 Scroll bar fading: Off"

    /** Plain-language announcement after a change. */
    fun announcement(enabled: Boolean): String =
        if (enabled) {
            "Scroll bar fading on — bars fade when not scrolling"
        } else {
            "Scroll bar fading off — bars stay visible"
        }
}
