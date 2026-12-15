package com.teleflip.app.browser

/**
 * Page layout choice for the in-app browser
 * (Via-browser parity), kept pure so the cycling,
 * sanitizing, and wording rules are unit-testable
 * without a WebView.
 *
 * The value selects a
 * [android.webkit.WebSettings.LayoutAlgorithm]:
 * how the engine lays a page out on the narrow
 * flip-phone screen. [DEFAULT_LAYOUT] is text
 * autosizing, the platform default TeleFlip has
 * always shipped, so existing installs see no
 * change; single column reflows a page into one
 * column the width of the screen for readers who
 * would rather scroll down than sideways, and
 * normal turns the engine's layout help off for
 * pages autosizing mangles. A mini-app session
 * always keeps the default whatever the stored
 * choice says, so a mini app keeps the exact
 * behaviour it shipped with. Unknown stored values
 * sanitize to the default.
 */
object BrowserLayoutAlgorithm {
    const val DEFAULT_LAYOUT = "text-autosizing"

    val LAYOUTS = listOf(DEFAULT_LAYOUT, "single-column", "normal")

    /** The next layout in the menu cycle, wrapping at the end. */
    fun next(current: String?): String {
        val index = LAYOUTS.indexOf(sanitize(current))
        return LAYOUTS[(index + 1) % LAYOUTS.size]
    }

    /**
     * A known layout, normalized; [DEFAULT_LAYOUT] for
     * anything else, so a stale or hand-edited prefs
     * value can never hand the WebView a bogus layout.
     */
    fun sanitize(layout: String?): String {
        val normalized = layout?.trim()?.lowercase()
        return if (normalized in LAYOUTS) normalized!! else DEFAULT_LAYOUT
    }

    /** The layout this session actually renders with. */
    fun effective(
        stored: String?,
        allowLayoutChoice: Boolean,
    ): String = if (allowLayoutChoice) sanitize(stored) else DEFAULT_LAYOUT

    /** Human-readable name for a layout, for menu and announcements. */
    fun displayName(layout: String?): String =
        when (sanitize(layout)) {
            "single-column" -> "Single column"
            "normal" -> "Normal"
            else -> "Text autosizing"
        }

    /** Menu label carrying the current choice. */
    fun menuLabel(layout: String?): String = "📰 Page layout: ${displayName(layout)}"

    /** Plain-language announcement after a change. */
    fun announcement(layout: String?): String =
        when (sanitize(layout)) {
            "single-column" -> "Page layout Single column — pages reflow to the screen width"
            "normal" -> "Page layout Normal — pages lay out as written"
            else -> "Page layout Text autosizing — text sized for the screen"
        }
}
