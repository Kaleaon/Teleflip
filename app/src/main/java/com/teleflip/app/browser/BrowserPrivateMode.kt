package com.teleflip.app.browser

/**
 * Private-mode rules (Via-browser parity), kept pure so the
 * history/cache decisions are unit-testable without a WebView.
 *
 * Private mode is session-only and deliberately narrow: pages
 * visited while it is on are not written to browser history
 * (and their titles never refresh a history entry), and the
 * WebView cache is bypassed so private pages are not read from
 * or left in the on-disk cache. Cookies and site storage are
 * shared with normal browsing and are NOT cleared — clearing
 * them would sign Joe out everywhere, so the toggle announces
 * exactly what it does instead of promising more.
 */
object BrowserPrivateMode {
    /** Whether a finished page may be written to history. */
    fun shouldRecordHistory(
        privateMode: Boolean,
        miniAppSession: Boolean,
    ): Boolean = !privateMode && !miniAppSession

    /** Whether the WebView may use its on-disk cache. */
    fun cacheEnabledFor(privateMode: Boolean): Boolean = !privateMode
}
