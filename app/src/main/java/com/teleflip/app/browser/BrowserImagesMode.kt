package com.teleflip.app.browser

/**
 * Images on/off WebView settings (Via-browser parity), kept
 * pure so the flag mapping is unit-testable without a WebView.
 *
 * Both flags move together: with images off,
 * loadsImagesAutomatically stops the automatic fetch and
 * blockNetworkImage blocks network image loads outright, so a
 * page cannot pull images back in through a later script.
 * With images on, both return to the WebView defaults.
 */
object BrowserImagesMode {
    /** Whether the WebView should fetch images automatically. */
    fun loadsImagesAutomaticallyFor(enabled: Boolean): Boolean = enabled

    /** Whether network image loads are blocked outright. */
    fun blockNetworkImageFor(enabled: Boolean): Boolean = !enabled
}
