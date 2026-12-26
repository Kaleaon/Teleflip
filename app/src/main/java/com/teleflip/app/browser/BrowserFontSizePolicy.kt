package com.teleflip.app.browser

/**
 * Font size ladders for the in-app browser
 * (Via-browser parity), kept pure so the cycling,
 * sanitizing, and wording rules for all four
 * [android.webkit.WebSettings] font-size slots are
 * unit-testable without a WebView.
 *
 * Each policy's [defaultSize] is the platform default
 * TeleFlip has always shipped, so existing installs see
 * no change. A mini-app session always keeps the default
 * whatever the stored choice says, so a mini app keeps
 * the exact behaviour it shipped with. Unknown or
 * out-of-range stored values sanitize to the nearest
 * step at or below, or the smallest step.
 */
enum class BrowserFontSizePolicy(
    val defaultSize: Int,
    val sizeSteps: List<Int>,
    private val icon: String,
    private val labelPrefix: String,
    private val announcementContext: String,
) {
    MINIMUM(
        defaultSize = 8,
        sizeSteps = listOf(8, 12, 16, 20, 24),
        icon = "🔠",
        labelPrefix = "Minimum font size",
        announcementContext = "smaller page text is shown at least this big",
    ),
    DEFAULT(
        defaultSize = 16,
        sizeSteps = listOf(12, 14, 16, 18, 20, 24),
        icon = "🔡",
        labelPrefix = "Default font size",
        announcementContext = "page text with no size of its own renders this big",
    ),
    FIXED(
        defaultSize = 13,
        sizeSteps = listOf(10, 12, 13, 15, 17, 20),
        icon = "🔡",
        labelPrefix = "Fixed font size",
        announcementContext = "code and monospace text with no size of its own renders this big",
    ),
    MINIMUM_LOGICAL(
        defaultSize = 8,
        sizeSteps = listOf(8, 12, 16, 20, 24),
        icon = "🔠",
        labelPrefix = "Minimum relative font size",
        announcementContext = "text sized relative to the page is shown at least this big",
    ),
    ;

    /** The next step in the menu cycle, wrapping at the end. */
    fun next(current: Int): Int {
        val index = sizeSteps.indexOf(sanitize(current))
        return sizeSteps[(index + 1) % sizeSteps.size]
    }

    /**
     * Nearest step at or below [size]; the smallest step
     * for anything below the ladder, so a stale or
     * hand-edited prefs value can never produce a weird
     * font size.
     */
    fun sanitize(size: Int): Int = sizeSteps.lastOrNull { it <= size } ?: sizeSteps.first()

    /** The size this session actually renders with. */
    fun effective(
        stored: Int,
        allowFontSizeChoice: Boolean,
    ): Int = if (allowFontSizeChoice) sanitize(stored) else defaultSize

    /** Menu label carrying the current choice. */
    fun menuLabel(size: Int): String = "$icon $labelPrefix: ${sanitize(size)}"

    /** Plain-language announcement after a change. */
    fun announcement(size: Int): String = "$labelPrefix ${sanitize(size)} — $announcementContext"
}
