package com.teleflip.app.browser

/**
 * Scroll-bar fade-delay choice for the in-app
 * browser, kept pure so the cycling, sanitizing,
 * and wording rules are unit-testable without a
 * WebView.
 *
 * The value selects how long the WebView's scroll
 * bars stay visible after scrolling stops before
 * they start to fade
 * ([android.view.View.setScrollBarDefaultDelayBeforeFade]).
 * [DEFAULT_DELAY_MS] is the platform default
 * TeleFlip has always shipped, so existing
 * installs see no change; a longer delay keeps
 * the bars up long enough for a D-pad reader to
 * glance at the reading position on a narrow
 * flip-phone screen before they vanish — the
 * reader's choice rather than a new default. A
 * mini-app session always keeps the default
 * whatever the stored choice says, so a mini app
 * keeps the exact appearance it shipped with.
 * Unknown stored values sanitize to the default.
 */
object BrowserScrollBarFadeDelay {
    const val DEFAULT_DELAY_MS = 300

    val DELAYS_MS = listOf(DEFAULT_DELAY_MS, 1000, 2500, 5000)

    /** The next delay in the menu cycle, wrapping at the end. */
    fun next(currentMs: Int): Int {
        val index = DELAYS_MS.indexOf(sanitize(currentMs))
        return DELAYS_MS[(index + 1) % DELAYS_MS.size]
    }

    /**
     * A known delay; [DEFAULT_DELAY_MS] for
     * anything else, so a stale or hand-edited
     * prefs value can never hand the WebView a
     * bogus delay.
     */
    fun sanitize(delayMs: Int): Int = if (delayMs in DELAYS_MS) delayMs else DEFAULT_DELAY_MS

    /** The delay this session actually renders with. */
    fun effective(
        storedMs: Int,
        allowDelayChoice: Boolean,
    ): Int = if (allowDelayChoice) sanitize(storedMs) else DEFAULT_DELAY_MS

    /** Human-readable name for a delay, for menu and announcements. */
    fun displayName(delayMs: Int): String =
        when (sanitize(delayMs)) {
            1000 -> "1 second"
            2500 -> "2.5 seconds"
            5000 -> "5 seconds"
            else -> "Default"
        }

    /** Menu label carrying the current choice. */
    fun menuLabel(delayMs: Int): String = "📜 Scroll bar fade delay: ${displayName(delayMs)}"

    /** Plain-language announcement after a change. */
    fun announcement(delayMs: Int): String = "Scroll bar fade delay ${displayName(delayMs)}"
}
