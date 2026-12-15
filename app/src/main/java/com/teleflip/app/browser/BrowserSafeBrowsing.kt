package com.teleflip.app.browser

/**
 * Safe-browsing rules (Via-browser parity), kept pure so
 * the effective-state and wording rules are unit-testable
 * without a WebView.
 *
 * Safe browsing checks pages against the WebView
 * provider's list of known dangerous sites and blocks
 * them before they load. The choice defaults on — the
 * platform default TeleFlip has always shipped. Turning
 * it off stops those checks (and the lookups behind
 * them) for browsing Joe would rather keep unchecked. A
 * mini-app session always keeps it on whatever the
 * stored choice says: a mini app is someone else's page
 * inside TeleFlip, so its links stay checked.
 */
object BrowserSafeBrowsing {
    /** Whether safe browsing checks pages. */
    fun effective(
        storedEnabled: Boolean,
        allowSafeBrowsingToggle: Boolean,
    ): Boolean = !allowSafeBrowsingToggle || storedEnabled

    /** Menu label carrying the current state. */
    fun menuLabel(enabled: Boolean): String = if (enabled) "🛡️ Safe browsing: on" else "🛡️ Safe browsing: off"

    /** Plain-language announcement after a toggle. */
    fun announcement(enabled: Boolean): String =
        if (enabled) {
            "Safe browsing on — known dangerous sites are blocked"
        } else {
            "Safe browsing off — sites are not checked for danger"
        }
}
