package com.teleflip.app.browser

/**
 * Default font size ladder for the in-app browser
 * (Via-browser parity), kept pure so the cycling,
 * sanitizing, and wording rules are unit-testable
 * without a WebView.
 *
 * The value is a [android.webkit.WebSettings.defaultFontSize]:
 * the size page text renders at when the page declares
 * no size of its own. [DEFAULT_SIZE] is the platform
 * default TeleFlip has always shipped, so existing
 * installs see no change; the other steps let plain
 * article text sit smaller (more per flip-phone screen)
 * or larger (easier to read) without touching text
 * zoom, which scales everything including headings the
 * page sized deliberately. A mini-app session always
 * keeps the default whatever the stored choice says, so
 * a mini app keeps the exact behaviour it shipped with.
 * Unknown or out-of-range stored values sanitize to the
 * nearest step at or below, or the smallest step.
 */
object BrowserDefaultFontSize {
    const val DEFAULT_SIZE = 16
    const val MAX_SIZE = 24

    val SIZE_STEPS = listOf(12, 14, 16, 18, 20, 24)

    /** The next step in the menu cycle, wrapping at the end. */
    fun next(current: Int): Int {
        val index = SIZE_STEPS.indexOf(sanitize(current))
        return SIZE_STEPS[(index + 1) % SIZE_STEPS.size]
    }

    /**
     * Nearest step at or below [size]; the smallest step
     * for anything below the ladder, so a stale or
     * hand-edited prefs value can never produce a weird
     * base size.
     */
    fun sanitize(size: Int): Int = SIZE_STEPS.lastOrNull { it <= size } ?: SIZE_STEPS.first()

    /** The base size this session actually renders with. */
    fun effective(
        stored: Int,
        allowFontSizeChoice: Boolean,
    ): Int = if (allowFontSizeChoice) sanitize(stored) else DEFAULT_SIZE

    /** Menu label carrying the current choice. */
    fun menuLabel(size: Int): String = "🔡 Default font size: ${sanitize(size)}"

    /** Plain-language announcement after a change. */
    fun announcement(size: Int): String = "Default font size ${sanitize(size)} — page text with no size of its own renders this big"
}
