package com.teleflip.app.browser

/**
 * Generic font family choices for the in-app browser
 * (Via-browser parity), kept pure so the cycling,
 * sanitizing, and wording rules for all six
 * [android.webkit.WebSettings] font-family slots are
 * unit-testable without a WebView.
 *
 * Each policy's [defaultFamily] is the platform default
 * TeleFlip has always shipped, so existing installs see
 * no change. A mini-app session always keeps the default
 * whatever the stored choice says, so a mini app keeps
 * the exact behaviour it shipped with. Unknown stored
 * values sanitize to [defaultFamily].
 */
enum class BrowserFontFamilyPolicy(
    val defaultFamily: String,
    val families: List<String>,
    private val labelPrefix: String,
    private val announcementContext: String,
) {
    STANDARD(
        defaultFamily = "sans-serif",
        families = listOf("sans-serif", "serif", "monospace"),
        labelPrefix = "Standard font",
        announcementContext = "shown where a page names no font",
    ),
    FIXED(
        defaultFamily = "monospace",
        families = listOf("monospace", "sans-serif", "serif"),
        labelPrefix = "Fixed font",
        announcementContext = "shown for code and preformatted text",
    ),
    SERIF(
        defaultFamily = "serif",
        families = listOf("serif", "sans-serif", "monospace"),
        labelPrefix = "Serif font",
        announcementContext = "shown where pages ask for serif",
    ),
    SANS_SERIF(
        defaultFamily = "sans-serif",
        families = listOf("sans-serif", "serif", "monospace"),
        labelPrefix = "Sans-serif font",
        announcementContext = "shown where pages ask for sans-serif",
    ),
    CURSIVE(
        defaultFamily = "cursive",
        families = listOf("cursive", "sans-serif", "serif"),
        labelPrefix = "Cursive font",
        announcementContext = "shown where pages ask for cursive",
    ),
    FANTASY(
        defaultFamily = "fantasy",
        families = listOf("fantasy", "sans-serif", "serif"),
        labelPrefix = "Fantasy font",
        announcementContext = "shown where pages ask for fantasy",
    ),
    ;

    /** The next family in the menu cycle, wrapping at the end. */
    fun next(current: String?): String {
        val index = families.indexOf(sanitize(current))
        return families[(index + 1) % families.size]
    }

    /**
     * A known generic family, normalized; [defaultFamily]
     * for anything else, so a stale or hand-edited prefs
     * value can never hand the WebView a bogus family.
     */
    fun sanitize(family: String?): String {
        val normalized = family?.trim()?.lowercase()
        return if (normalized != null && normalized in families) normalized else defaultFamily
    }

    /** The family this session actually renders with. */
    fun effective(
        stored: String?,
        allowFamilyChoice: Boolean,
    ): String = if (allowFamilyChoice) sanitize(stored) else defaultFamily

    /** Human-readable name for a family, for menu and announcements. */
    fun displayName(family: String?): String =
        when (sanitize(family)) {
            "sans-serif" -> "Sans-serif"
            "serif" -> "Serif"
            "monospace" -> "Monospace"
            "cursive" -> "Cursive"
            "fantasy" -> "Fantasy"
            else -> defaultFamily.replaceFirstChar { it.uppercase() }
        }

    /** Menu label carrying the current choice. */
    fun menuLabel(family: String?): String = "🔠 $labelPrefix: ${displayName(family)}"

    /** Plain-language announcement after a change. */
    fun announcement(family: String?): String = "$labelPrefix ${displayName(family)} — $announcementContext"
}
