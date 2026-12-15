package com.teleflip.app.browser

/**
 * Third-party-cookies rules (Via-browser parity), kept
 * pure so the effective-state and wording rules are
 * unit-testable without a WebView.
 *
 * Embedded content from other sites (sign-in widgets,
 * comment frames) sometimes needs its own cookies, but
 * they are also how trackers follow Joe across sites, so
 * the choice defaults off — the platform default — and
 * turning it on is a deliberate, per-browser lever. A
 * mini-app session never accepts third-party cookies
 * whatever the stored choice says: mini apps get their
 * own first-party cookies (see [BrowserCookies]), and
 * the browser's choice must not widen what embedded
 * content inside a mini app can store.
 */
object BrowserThirdPartyCookies {
    /** Whether third-party cookies are actually accepted. */
    fun effective(
        storedEnabled: Boolean,
        allowThirdPartyCookiesToggle: Boolean,
    ): Boolean = allowThirdPartyCookiesToggle && storedEnabled

    /** Menu label carrying the current state. */
    fun menuLabel(enabled: Boolean): String = if (enabled) "🍪 Third-party cookies: on" else "🍪 Third-party cookies: off"

    /** Plain-language announcement after a toggle. */
    fun announcement(enabled: Boolean): String =
        if (enabled) {
            "Third-party cookies on — embedded content can remember you"
        } else {
            "Third-party cookies off — embedded content cannot track you"
        }
}
