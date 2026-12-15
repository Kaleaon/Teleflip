package com.teleflip.app.browser

/**
 * Text encodings a page can be decoded with when it does not
 * declare its own (Via-browser parity), kept pure so the
 * cycling, sanitizing, and wording rules are unit-testable
 * without a WebView.
 *
 * UTF-8 is the default — the platform default TeleFlip has
 * always shipped, so existing installs see no change. The
 * other choices exist for older pages that declare nothing
 * and render as mojibake under UTF-8: Western European
 * (ISO-8859-1 / Windows-1252) and Japanese (Shift_JIS)
 * pages are the common cases. A mini-app session always
 * keeps UTF-8 whatever the stored choice says, so a mini
 * app keeps the exact behaviour it shipped with. The
 * stored [id] is the charset name handed to the WebView;
 * unknown or missing ids fall back to the default.
 */
enum class BrowserTextEncoding(
    val id: String,
    val label: String,
) {
    UTF_8("UTF-8", "UTF-8"),
    ISO_8859_1("ISO-8859-1", "ISO-8859-1"),
    WINDOWS_1252("windows-1252", "Windows-1252"),
    SHIFT_JIS("Shift_JIS", "Shift_JIS"),
    ;

    /** The next choice in the menu cycle, wrapping at the end. */
    fun next(): BrowserTextEncoding = entries[(ordinal + 1) % entries.size]

    companion object {
        val DEFAULT: BrowserTextEncoding = UTF_8

        fun fromId(id: String?): BrowserTextEncoding = entries.firstOrNull { it.id == id } ?: DEFAULT

        /** The encoding this session actually decodes with. */
        fun effective(
            stored: BrowserTextEncoding,
            allowEncodingChoice: Boolean,
        ): BrowserTextEncoding = if (allowEncodingChoice) stored else DEFAULT

        /** Menu label carrying the current choice. */
        fun menuLabel(choice: BrowserTextEncoding): String = "🔤 Text encoding: ${choice.label}"

        /** Plain-language announcement after a change. */
        fun announcement(choice: BrowserTextEncoding): String = "Text encoding ${choice.label} — pages that declare none are read as ${choice.label}"
    }
}
