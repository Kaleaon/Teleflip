package com.teleflip.app.browser

/**
 * Fit-page-width choice for the in-app browser, kept
 * pure so the effective-value and wording rules are
 * unit-testable without a WebView.
 *
 * The value drives the WebView's wide-viewport and
 * overview settings together
 * ([android.webkit.WebSettings.setUseWideViewPort]
 * and
 * [android.webkit.WebSettings.setLoadWithOverviewMode]):
 * with both on, a page that declares no viewport of
 * its own is laid out at a desktop-like width and
 * then zoomed out so the whole width fits the
 * screen, instead of rendering at phone width with
 * its right-hand side cut off. That matters most
 * for older desktop pages on a 480-pixel flip
 * screen, where the alternative is D-pad scrolling
 * sideways line by line. Off is the platform
 * default TeleFlip has always shipped, so existing
 * installs see no change; pages that declare their
 * own viewport are unaffected either way, which is
 * why this is a reader's choice rather than a new
 * default. A mini-app session always keeps it off
 * whatever the stored choice says, so a mini app
 * lays out exactly as it shipped.
 */
object BrowserFitPageWidth {
    /** The value this session actually renders with. */
    fun effective(
        storedEnabled: Boolean,
        allowFitPageWidthToggle: Boolean,
    ): Boolean = if (allowFitPageWidthToggle) storedEnabled else false

    /** Menu label carrying the current choice. */
    fun menuLabel(enabled: Boolean): String = if (enabled) "↔️ Fit page width: On" else "↔️ Fit page width: Off"

    /** Plain-language announcement after a change. */
    fun announcement(enabled: Boolean): String =
        if (enabled) {
            "Fit page width on — wide pages zoom out to fit the screen"
        } else {
            "Fit page width off — pages render at phone width"
        }
}
