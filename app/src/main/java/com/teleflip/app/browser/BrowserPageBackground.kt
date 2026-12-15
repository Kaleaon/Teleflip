package com.teleflip.app.browser

/**
 * Page-background choice for the in-app browser,
 * kept pure so the cycling, sanitizing, and
 * wording rules are unit-testable without a
 * WebView.
 *
 * The stored value is the ARGB colour itself,
 * handed to [android.view.View.setBackgroundColor]
 * on the WebView — which nothing in the browser
 * set before, so every page load flashed the
 * platform's white while the page arrived, and a
 * page that paints no background of its own sat
 * on white. [WHITE] (0xFFFFFFFF, the shipped
 * platform behaviour) stays the default;
 * [BLACK] (0xFF000000) and [DARK_GREY]
 * (0xFF212121) kill the white flash for reading
 * at night and sit behind transparent pages
 * instead. The choice only colours what shows
 * before and behind the page — a page that paints
 * its own background looks exactly as it did.
 *
 * A mini-app session always keeps [WHITE]
 * whatever the stored choice says, so a mini app
 * renders exactly as it shipped. Unknown stored
 * values sanitize to [WHITE].
 */
object BrowserPageBackground {
    /** Opaque white: the shipped platform background. */
    const val WHITE = -1

    /** Opaque black: no white flash at night. */
    const val BLACK = -16777216

    /** Opaque dark grey: softer than black behind pages. */
    const val DARK_GREY = -14606047

    val COLOURS = listOf(WHITE, BLACK, DARK_GREY)

    /** The next colour in the menu cycle, wrapping at the end. */
    fun next(currentColour: Int): Int {
        val index = COLOURS.indexOf(sanitize(currentColour))
        return COLOURS[(index + 1) % COLOURS.size]
    }

    /**
     * A known colour; [WHITE] for anything else,
     * so a stale or hand-edited prefs value can
     * never hand the WebView a bogus background.
     */
    fun sanitize(colour: Int): Int = if (colour in COLOURS) colour else WHITE

    /** The colour this session actually shows. */
    fun effective(
        storedColour: Int,
        allowBackgroundChoice: Boolean,
    ): Int = if (allowBackgroundChoice) sanitize(storedColour) else WHITE

    /** Human-readable name for a colour, for menu and announcements. */
    fun displayName(colour: Int): String =
        when (sanitize(colour)) {
            BLACK -> "Black"
            DARK_GREY -> "Dark grey"
            else -> "White"
        }

    /** Menu label carrying the current choice. */
    fun menuLabel(colour: Int): String = "🎨 Page background: ${displayName(colour)}"

    /** Plain-language announcement after a change. */
    fun announcement(colour: Int): String = "Page background ${displayName(colour)}"
}
