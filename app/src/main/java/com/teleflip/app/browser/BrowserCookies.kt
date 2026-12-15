package com.teleflip.app.browser

/**
 * Allow-cookies rules (Via-browser parity), kept pure so
 * the effective-state and wording rules are unit-testable
 * without a WebView.
 *
 * Cookies keep Joe signed in to sites, so the choice
 * defaults on; turning it off is a privacy lever for
 * browsing that should not remember him. A mini-app
 * session always accepts cookies whatever the stored
 * choice says: mini apps expect their sign-in cookies,
 * and the browser's privacy choice must not break them.
 */
object BrowserCookies {
    /** Whether cookies are actually accepted. */
    fun effective(
        storedEnabled: Boolean,
        allowCookiesToggle: Boolean,
    ): Boolean = !allowCookiesToggle || storedEnabled

    /** Menu label carrying the current state. */
    fun menuLabel(enabled: Boolean): String = if (enabled) "🍪 Cookies: on" else "🍪 Cookies: off"

    /** Plain-language announcement after a toggle. */
    fun announcement(enabled: Boolean): String = if (enabled) "Cookies on — sites can keep you signed in" else "Cookies off — sites may sign you out"
}
