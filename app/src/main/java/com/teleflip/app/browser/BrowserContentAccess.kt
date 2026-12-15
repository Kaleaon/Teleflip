package com.teleflip.app.browser

/**
 * Content-access rules (Via-browser parity), kept pure so
 * the effective-state and wording rules are unit-testable
 * without a WebView.
 *
 * Content access lets a page load `content://` addresses —
 * data other apps on the phone publish through content
 * providers. The choice defaults on — the platform default
 * TeleFlip has always shipped (file access, by contrast,
 * is already switched off outright). Turning it off stops
 * pages reaching into other apps' published data, at the
 * cost of the rare page that legitimately embeds such an
 * address. A mini-app session always keeps it on whatever
 * the stored choice says, so a mini app keeps the exact
 * behaviour it shipped with.
 */
object BrowserContentAccess {
    /** Whether pages may load content:// addresses in this session. */
    fun effective(
        storedEnabled: Boolean,
        allowContentAccessToggle: Boolean,
    ): Boolean = !allowContentAccessToggle || storedEnabled

    /** Menu label carrying the current state. */
    fun menuLabel(enabled: Boolean): String = if (enabled) "📂 Content access: on" else "📂 Content access: off"

    /** Plain-language announcement after a toggle. */
    fun announcement(enabled: Boolean): String =
        if (enabled) {
            "Content access on — pages can load data other apps publish"
        } else {
            "Content access off — pages cannot load data other apps publish"
        }
}
