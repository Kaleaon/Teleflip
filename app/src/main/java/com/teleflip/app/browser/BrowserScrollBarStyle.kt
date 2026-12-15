package com.teleflip.app.browser

/**
 * Scroll-bar style choice for the in-app browser,
 * kept pure so the cycling, sanitizing, and
 * wording rules are unit-testable without a
 * WebView.
 *
 * The value selects the WebView's scroll-bar
 * style ([android.view.View.setScrollBarStyle]):
 * whether the bars float over the page edge
 * (overlay) or sit in reserved space beside it
 * (inset), inside or outside the padding.
 * [DEFAULT_STYLE] is the platform default
 * TeleFlip has always shipped, so existing
 * installs see no change; inset styles keep the
 * bar off the text on a narrow flip-phone screen
 * at the cost of a sliver of width — the reader's
 * choice rather than a new default. A mini-app
 * session always keeps the default whatever the
 * stored choice says, so a mini app keeps the
 * exact appearance it shipped with. Unknown
 * stored values sanitize to the default.
 */
object BrowserScrollBarStyle {
    const val DEFAULT_STYLE = "inside-overlay"

    val STYLES = listOf(DEFAULT_STYLE, "inside-inset", "outside-overlay", "outside-inset")

    /** The next style in the menu cycle, wrapping at the end. */
    fun next(current: String?): String {
        val index = STYLES.indexOf(sanitize(current))
        return STYLES[(index + 1) % STYLES.size]
    }

    /**
     * A known style id, normalized; [DEFAULT_STYLE]
     * for anything else, so a stale or hand-edited
     * prefs value can never hand the WebView a
     * bogus style.
     */
    fun sanitize(style: String?): String {
        val normalized = style?.trim()?.lowercase()
        return if (normalized in STYLES) normalized!! else DEFAULT_STYLE
    }

    /** The style this session actually renders with. */
    fun effective(
        stored: String?,
        allowStyleChoice: Boolean,
    ): String = if (allowStyleChoice) sanitize(stored) else DEFAULT_STYLE

    /** Human-readable name for a style, for menu and announcements. */
    fun displayName(style: String?): String =
        when (sanitize(style)) {
            "inside-inset" -> "Inside, beside text"
            "outside-overlay" -> "Outside, over page"
            "outside-inset" -> "Outside, beside text"
            else -> "Inside, over page"
        }

    /** Menu label carrying the current choice. */
    fun menuLabel(style: String?): String = "📜 Scroll bar style: ${displayName(style)}"

    /** Plain-language announcement after a change. */
    fun announcement(style: String?): String = "Scroll bar style ${displayName(style)}"
}
