package com.teleflip.app.browser

/**
 * Sans-serif font family choice for the in-app
 * browser (Via-browser parity), kept pure so the
 * cycling, sanitizing, and wording rules are
 * unit-testable without a WebView.
 *
 * The value is a
 * [android.webkit.WebSettings.sansSerifFontFamily]:
 * the generic family text falls back to when a page
 * asks for sans-serif without naming a font of its
 * own. [DEFAULT_FAMILY] is the platform default
 * TeleFlip has always shipped, so existing installs
 * see no change; serif and monospace exist for
 * readers who find them easier on a flip-phone
 * screen even where a page asked for sans-serif. A
 * mini-app session always keeps the default
 * whatever the stored choice says, so a mini app
 * keeps the exact behaviour it shipped with.
 * Unknown stored values sanitize to the default.
 */
object BrowserSansSerifFontFamily {
    const val DEFAULT_FAMILY = "sans-serif"

    val FAMILIES = listOf(DEFAULT_FAMILY, "serif", "monospace")

    /** The next family in the menu cycle, wrapping at the end. */
    fun next(current: String?): String {
        val index = FAMILIES.indexOf(sanitize(current))
        return FAMILIES[(index + 1) % FAMILIES.size]
    }

    /**
     * A known generic family, normalized; [DEFAULT_FAMILY]
     * for anything else, so a stale or hand-edited prefs
     * value can never hand the WebView a bogus family.
     */
    fun sanitize(family: String?): String {
        val normalized = family?.trim()?.lowercase()
        return if (normalized in FAMILIES) normalized!! else DEFAULT_FAMILY
    }

    /** The family this session actually renders with. */
    fun effective(
        stored: String?,
        allowFamilyChoice: Boolean,
    ): String = if (allowFamilyChoice) sanitize(stored) else DEFAULT_FAMILY

    /** Human-readable name for a family, for menu and announcements. */
    fun displayName(family: String?): String =
        when (sanitize(family)) {
            "serif" -> "Serif"
            "monospace" -> "Monospace"
            else -> "Sans-serif"
        }

    /** Menu label carrying the current choice. */
    fun menuLabel(family: String?): String = "🔠 Sans-serif font: ${displayName(family)}"

    /** Plain-language announcement after a change. */
    fun announcement(family: String?): String = "Sans-serif font ${displayName(family)} — shown where pages ask for sans-serif"
}
