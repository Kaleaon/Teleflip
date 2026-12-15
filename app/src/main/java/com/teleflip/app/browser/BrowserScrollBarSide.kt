package com.teleflip.app.browser

/**
 * Scroll-bar side choice for the in-app browser,
 * kept pure so the cycling, sanitizing, and
 * wording rules are unit-testable without a
 * WebView.
 *
 * The value selects which edge the WebView's
 * vertical scroll bar sits on
 * ([android.view.View.setVerticalScrollbarPosition]).
 * [DEFAULT_SIDE] is the platform default TeleFlip
 * has always shipped, so existing installs see no
 * change; the left side keeps the bar clear of
 * right-edge page controls on a narrow flip-phone
 * screen — the reader's choice rather than a new
 * default. A mini-app session always keeps the
 * default whatever the stored choice says, so a
 * mini app keeps the exact appearance it shipped
 * with. Unknown stored values sanitize to the
 * default.
 */
object BrowserScrollBarSide {
    const val DEFAULT_SIDE = "right"

    val SIDES = listOf(DEFAULT_SIDE, "left")

    /** The next side in the menu cycle, wrapping at the end. */
    fun next(current: String?): String {
        val index = SIDES.indexOf(sanitize(current))
        return SIDES[(index + 1) % SIDES.size]
    }

    /**
     * A known side id, normalized; [DEFAULT_SIDE]
     * for anything else, so a stale or hand-edited
     * prefs value can never hand the WebView a
     * bogus side.
     */
    fun sanitize(side: String?): String {
        val normalized = side?.trim()?.lowercase()
        return if (normalized in SIDES) normalized!! else DEFAULT_SIDE
    }

    /** The side this session actually renders with. */
    fun effective(
        stored: String?,
        allowSideChoice: Boolean,
    ): String = if (allowSideChoice) sanitize(stored) else DEFAULT_SIDE

    /** Human-readable name for a side, for menu and announcements. */
    fun displayName(side: String?): String =
        when (sanitize(side)) {
            "left" -> "Left"
            else -> "Right"
        }

    /** Menu label carrying the current choice. */
    fun menuLabel(side: String?): String = "📜 Scroll bar side: ${displayName(side)}"

    /** Plain-language announcement after a change. */
    fun announcement(side: String?): String = "Scroll bar side ${displayName(side)}"
}
