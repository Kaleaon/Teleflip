package com.teleflip.app.browser

/**
 * Pop-up window rules (Via-browser parity), kept pure so
 * the effective-state and wording rules are unit-testable
 * without a WebView.
 *
 * Pop-ups are the extra windows a page's scripts try to
 * open on their own — sign-in flows and payment pages
 * sometimes need them, ad pages abuse them. The choice
 * defaults off — the behaviour TeleFlip has always
 * shipped, so a page's scripts cannot open windows by
 * themselves. Turning it on is for the site whose
 * sign-in or checkout only works in a pop-up.
 * A mini-app session never enables it whatever the
 * stored choice says: a mini app is someone else's page
 * inside TeleFlip, and its scripts opening windows
 * would take over a screen Joe opened for the mini app,
 * not for his own browsing choice.
 */
object BrowserPopups {
    /** Whether page scripts may open pop-up windows in this session. */
    fun effective(
        storedEnabled: Boolean,
        allowPopupsToggle: Boolean,
    ): Boolean = allowPopupsToggle && storedEnabled

    /** Menu label carrying the current state. */
    fun menuLabel(enabled: Boolean): String = if (enabled) "🪟 Pop-up windows: on" else "🪟 Pop-up windows: off"

    /** Plain-language announcement after a toggle. */
    fun announcement(enabled: Boolean): String =
        if (enabled) {
            "Pop-up windows on — pages can open extra windows by themselves"
        } else {
            "Pop-up windows off — pages cannot open extra windows by themselves"
        }
}
