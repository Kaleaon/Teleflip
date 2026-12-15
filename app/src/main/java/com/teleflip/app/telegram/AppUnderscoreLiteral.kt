package com.teleflip.app.telegram

/**
 * Keeps underscores literal in anything after "app" and inside
 * @handles (Joe, Dec 15 2026): identifiers and paths like
 * app_build_gradle or app/src/main_file.kt, and mentions like
 * @linkpoint_flip, must never turn into MarkdownV2 italic (which
 * also breaks the mention) when a message is parsed for sending.
 * Escapes each such underscore for the parser; the rendered
 * message shows the plain underscore with no formatting. Underscores
 * elsewhere keep their MarkdownV2 meaning, and code spans, link
 * destinations, and already-escaped underscores are left untouched.
 */
object AppUnderscoreLiteral {
    private val SEGMENT_CHARS = setOf('_', '/', '.', '-')

    private class ScanState {
        var inCode = false
        var inLinkDestination = false
    }

    fun escapeForMarkdownV2(text: String): String {
        if (!text.contains('_')) return text
        val sb = StringBuilder(text.length)
        val state = ScanState()
        var index = 0
        while (index < text.length) {
            index += appendStep(text, index, state, sb)
        }
        return sb.toString()
    }

    /** Appends the next character(s) and returns how many were consumed. */
    private fun appendStep(
        text: String,
        index: Int,
        state: ScanState,
        sb: StringBuilder,
    ): Int {
        val ch = text[index]
        val next = text.getOrNull(index + 1)
        return when {
            ch == '\\' && next != null -> {
                sb.append(ch).append(next)
                2
            }
            ch == '`' -> {
                state.inCode = !state.inCode
                sb.append(ch)
                1
            }
            isLinkDestinationStart(ch, next, state) -> {
                state.inLinkDestination = true
                sb.append(ch).append('(')
                2
            }
            state.inLinkDestination && ch == ')' -> {
                state.inLinkDestination = false
                sb.append(ch)
                1
            }
            needsEscape(ch, state) && (isAfterApp(text, index) || isInMention(text, index)) -> {
                sb.append('\\').append(ch)
                1
            }
            else -> {
                sb.append(ch)
                1
            }
        }
    }

    private fun isLinkDestinationStart(
        ch: Char,
        next: Char?,
        state: ScanState,
    ): Boolean = !state.inCode && ch == ']' && next == '('

    private fun needsEscape(
        ch: Char,
        state: ScanState,
    ): Boolean = ch == '_' && !state.inCode && !state.inLinkDestination

    /**
     * True when the underscore sits in a segment (identifier or path,
     * bounded by whitespace or other punctuation) that starts with
     * "app" followed by a separator, e.g. app_foo, app/src, app.kt.
     */
    private fun isAfterApp(
        text: String,
        underscoreIndex: Int,
    ): Boolean {
        var start = underscoreIndex
        while (start > 0 && isSegmentChar(text[start - 1])) {
            start--
        }
        val segment = text.substring(start, underscoreIndex)
        if (segment.length < 3 || !segment.startsWith("app", ignoreCase = true)) {
            return false
        }
        return segment.length == 3 || segment[3] in SEGMENT_CHARS
    }

    private fun isSegmentChar(ch: Char): Boolean = ch.isLetterOrDigit() || ch in SEGMENT_CHARS

    /**
     * True when the underscore sits inside an @mention: scanning back
     * over username characters reaches '@' that starts a mention
     * (at the start, or after a non-username character, so an email
     * like user@host_name is not treated as a mention).
     */
    private fun isInMention(
        text: String,
        underscoreIndex: Int,
    ): Boolean {
        var start = underscoreIndex
        while (start > 0 && isUsernameChar(text[start - 1])) {
            start--
        }
        if (start == underscoreIndex || start == 0 || text[start - 1] != '@') {
            return false
        }
        if (!text[start].isLetter()) {
            return false
        }
        val beforeAt = text.getOrNull(start - 2)
        return beforeAt == null || !isUsernameChar(beforeAt)
    }

    private fun isUsernameChar(ch: Char): Boolean = ch.isLetterOrDigit() || ch == '_'
}
