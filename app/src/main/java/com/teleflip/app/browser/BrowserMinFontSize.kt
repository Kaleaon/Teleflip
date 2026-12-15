package com.teleflip.app.browser

/**
 * Minimum font size ladder for the in-app browser
 * (Via-browser parity), kept pure so the cycling,
 * sanitizing, and wording rules are unit-testable
 * without a WebView.
 *
 * The value is a [android.webkit.WebSettings.minimumFontSize]:
 * page text smaller than it is shown at this size instead.
 * [DEFAULT_SIZE] is the platform default TeleFlip has
 * always shipped, so existing installs see no change;
 * the larger steps exist for pages whose fine print is
 * unreadable on a flip-phone screen even at full text
 * zoom, since zoom scales text but a page can still
 * declare tiny absolute sizes. A mini-app session always
 * keeps the default whatever the stored choice says, so
 * a mini app keeps the exact behaviour it shipped with.
 * Unknown or out-of-range stored values sanitize to the
 * nearest step at or below, or the default.
 */
object BrowserMinFontSize {
    const val DEFAULT_SIZE = 8
    const val MAX_SIZE = 24

    val SIZE_STEPS = listOf(8, 12, 16, 20, 24)

    /** The next step in the menu cycle, wrapping at the end. */
    fun next(current: Int): Int {
        val index = SIZE_STEPS.indexOf(sanitize(current))
        return SIZE_STEPS[(index + 1) % SIZE_STEPS.size]
    }

    /**
     * Nearest step at or below [size]; [DEFAULT_SIZE] for
     * anything below the ladder, so a stale or hand-edited
     * prefs value can never produce a weird floor.
     */
    fun sanitize(size: Int): Int = SIZE_STEPS.lastOrNull { it <= size } ?: DEFAULT_SIZE

    /** The floor this session actually renders with. */
    fun effective(
        stored: Int,
        allowMinFontChoice: Boolean,
    ): Int = if (allowMinFontChoice) sanitize(stored) else DEFAULT_SIZE

    /** Menu label carrying the current choice. */
    fun menuLabel(size: Int): String = "🔠 Minimum font size: ${sanitize(size)}"

    /** Plain-language announcement after a change. */
    fun announcement(size: Int): String = "Minimum font size ${sanitize(size)} — smaller page text is shown at least this big"
}
