package com.teleflip.app.browser

/**
 * Desktop-mode user agent (Via-browser parity), kept pure so the
 * choice is unit-testable without a WebView.
 *
 * Desktop mode asks sites for their desktop layout: a Linux/X11
 * Chrome user agent with no Android or Mobile token, which is
 * what sites key their mobile/desktop split on. The version is
 * deliberately generic — sites that sniff exact versions are
 * rare, and a stale-but-plausible agent ages better than a fake
 * bleeding-edge one.
 */
object BrowserDesktopMode {
    const val DESKTOP_USER_AGENT =
        "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 " +
            "(KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36"

    /** The agent to present: desktop when [enabled], else the WebView default. */
    fun userAgentFor(
        enabled: Boolean,
        defaultUserAgent: String,
    ): String = if (enabled) DESKTOP_USER_AGENT else defaultUserAgent
}
