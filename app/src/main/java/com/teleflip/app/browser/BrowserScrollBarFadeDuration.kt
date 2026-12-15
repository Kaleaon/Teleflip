package com.teleflip.app.browser

/**
 * Scroll-bar fade-duration choice for the in-app
 * browser, kept pure so the cycling, sanitizing,
 * and wording rules are unit-testable without a
 * WebView.
 *
 * The value selects how long the WebView's scroll
 * bars take to fade out once fading starts
 * ([android.view.View.setScrollBarFadeDuration]),
 * the companion to the fade delay: the delay says
 * how long the bars stay up, this says how
 * gradually they leave. [DEFAULT_DURATION_MS] is
 * the platform default TeleFlip has always
 * shipped, so existing installs see no change; a
 * longer duration makes the bars dissolve slowly
 * enough that a D-pad reader still catches the
 * reading position as they go, instead of the
 * bars blinking out on a narrow flip-phone
 * screen — the reader's choice rather than a new
 * default. A mini-app session always keeps the
 * default whatever the stored choice says, so a
 * mini app keeps the exact appearance it shipped
 * with. Unknown stored values sanitize to the
 * default.
 */
object BrowserScrollBarFadeDuration {
    const val DEFAULT_DURATION_MS = 250

    val DURATIONS_MS = listOf(DEFAULT_DURATION_MS, 500, 1000, 2000)

    /** The next duration in the menu cycle, wrapping at the end. */
    fun next(currentMs: Int): Int {
        val index = DURATIONS_MS.indexOf(sanitize(currentMs))
        return DURATIONS_MS[(index + 1) % DURATIONS_MS.size]
    }

    /**
     * A known duration; [DEFAULT_DURATION_MS] for
     * anything else, so a stale or hand-edited
     * prefs value can never hand the WebView a
     * bogus duration.
     */
    fun sanitize(durationMs: Int): Int = if (durationMs in DURATIONS_MS) durationMs else DEFAULT_DURATION_MS

    /** The duration this session actually renders with. */
    fun effective(
        storedMs: Int,
        allowDurationChoice: Boolean,
    ): Int = if (allowDurationChoice) sanitize(storedMs) else DEFAULT_DURATION_MS

    /** Human-readable name for a duration, for menu and announcements. */
    fun displayName(durationMs: Int): String =
        when (sanitize(durationMs)) {
            500 -> "0.5 seconds"
            1000 -> "1 second"
            2000 -> "2 seconds"
            else -> "Default"
        }

    /** Menu label carrying the current choice. */
    fun menuLabel(durationMs: Int): String = "📜 Scroll bar fade duration: ${displayName(durationMs)}"

    /** Plain-language announcement after a change. */
    fun announcement(durationMs: Int): String = "Scroll bar fade duration ${displayName(durationMs)}"
}
