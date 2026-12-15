package com.teleflip.app.browser

/**
 * Offscreen pre-raster choice for the in-app
 * browser, kept pure so the effective-value and
 * wording rules are unit-testable without a
 * WebView.
 *
 * The value selects
 * [android.webkit.WebSettings.setOffscreenPreRaster]:
 * whether the engine renders the parts of a page
 * outside the visible screen ahead of time. Off is
 * the platform default TeleFlip has always
 * shipped, so existing installs see no change;
 * turning it on can make scrolling a long page
 * smoother because the next screenful is already
 * drawn, at the cost of more memory — a real
 * trade on a low-RAM flip phone, so it stays the
 * reader's choice rather than a new default. A
 * mini-app session always keeps it off whatever
 * the stored choice says, so a mini app keeps the
 * exact behaviour (and memory footprint) it
 * shipped with.
 */
object BrowserOffscreenPreRaster {
    /** The value this session actually renders with. */
    fun effective(
        storedEnabled: Boolean,
        allowPreRasterToggle: Boolean,
    ): Boolean = storedEnabled && allowPreRasterToggle

    /** Menu label carrying the current choice. */
    fun menuLabel(enabled: Boolean): String = if (enabled) "🖼️ Pre-render off-screen: On" else "🖼️ Pre-render off-screen: Off"

    /** Plain-language announcement after a change. */
    fun announcement(enabled: Boolean): String =
        if (enabled) {
            "Pre-render off-screen on — smoother scrolling, uses more memory"
        } else {
            "Pre-render off-screen off — pages draw as you scroll"
        }
}
