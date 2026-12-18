// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

/**
 * Pure-Kotlin policy for customizable Quick Replies: default phrases,
 * per-account preference keys, JSON string-array serialization, 27-item
 * cap (three 9-item pages), CRUD/reorder transforms, and reply-context
 * banner formatting.
 */
object QuickReplyPolicy {
    const val MAX_QUICK_REPLIES = 27
    private const val REPLY_SNIPPET_MAX_CHARS = 35

    val DEFAULT_QUICK_REPLIES: List<String> =
        listOf(
            "OK! 👍",
            "On my way! 🚗",
            "Call you in a few minutes.",
            "Sounds good!",
            "Can't talk right now, will reply later.",
            "Sent from my Android Flip Phone 📱",
        )

    fun prefKeyForSlot(slot: Int): String = "pref_quick_replies_acct${AccountSlotPolicy.normalizeSlot(slot)}"

    fun normalizePhrase(raw: String): String? = raw.trim().takeIf { it.isNotEmpty() }

    fun sanitize(phrases: List<String>): List<String> = phrases.mapNotNull(::normalizePhrase).take(MAX_QUICK_REPLIES)

    fun add(
        current: List<String>,
        rawPhrase: String,
    ): List<String>? {
        val phrase = normalizePhrase(rawPhrase) ?: return null
        if (current.size >= MAX_QUICK_REPLIES) return null
        return current + phrase
    }

    fun edit(
        current: List<String>,
        index: Int,
        rawPhrase: String,
    ): List<String>? {
        if (index !in current.indices) return null
        val phrase = normalizePhrase(rawPhrase) ?: return null
        return current.toMutableList().apply { set(index, phrase) }
    }

    fun delete(
        current: List<String>,
        index: Int,
    ): List<String> {
        if (index !in current.indices) return current
        return current.toMutableList().apply { removeAt(index) }
    }

    fun move(
        current: List<String>,
        index: Int,
        delta: Int,
    ): List<String> {
        val target = index + delta
        if (index !in current.indices || target !in current.indices || target == index) return current
        return current.toMutableList().apply {
            val item = removeAt(index)
            add(target, item)
        }
    }

    fun formatReplyBanner(
        replying: MessageModel,
        quote: QuoteChunk? = null,
    ): String {
        if (quote != null) {
            return QuoteReplyPolicy.formatReplyBarPreview(replying.senderName, quote)
        }
        val snippet = replying.text.ifBlank { replying.mediaCaption }.trim().take(REPLY_SNIPPET_MAX_CHARS)
        return if (snippet.isNotEmpty()) {
            "↩ Replying to ${replying.senderName}: $snippet"
        } else {
            "↩ Replying to ${replying.senderName}"
        }
    }

    fun encode(phrases: List<String>): String {
        val sanitized = sanitize(phrases)
        val out = StringBuilder("[")
        sanitized.forEachIndexed { index, phrase ->
            if (index > 0) out.append(',')
            appendJsonString(out, phrase)
        }
        out.append(']')
        return out.toString()
    }

    /**
     * Decodes a persisted JSON string array. Returns `null` when [raw] is
     * `null` (unseeded first launch) or malformed so the repository can
     * seed defaults safely. Returns `emptyList()` for `"[]"`.
     */
    fun decode(raw: String?): List<String>? {
        if (raw == null) return null
        val parser = JsonStringArrayParser(raw)
        val parsed = parser.parse() ?: return null
        return sanitize(parsed)
    }
}

private const val HEX_DIGITS_PER_CHAR = 4

private fun appendJsonString(
    out: StringBuilder,
    value: String,
) {
    out.append('"')
    for (ch in value) {
        when (ch) {
            '"' -> out.append("\\\"")
            '\\' -> out.append("\\\\")
            '\b' -> out.append("\\b")
            '\u000C' -> out.append("\\f")
            '\n' -> out.append("\\n")
            '\r' -> out.append("\\r")
            '\t' -> out.append("\\t")
            else ->
                if (ch < ' ') {
                    out.append("\\u")
                    out.append(ch.code.toString(16).padStart(HEX_DIGITS_PER_CHAR, '0'))
                } else {
                    out.append(ch)
                }
        }
    }
    out.append('"')
}

private class JsonStringArrayParser(
    private val input: String,
) {
    private var pos: Int = 0

    fun parse(): List<String>? {
        skipWhitespace()
        if (!consume('[')) return null
        val result = mutableListOf<String>()
        skipWhitespace()
        if (peek() == ']') {
            pos++
            skipWhitespace()
            return if (pos == input.length) result else null
        }
        while (true) {
            skipWhitespace()
            val item = parseString() ?: return null
            result.add(item)
            skipWhitespace()
            when (peek()) {
                ',' -> pos++
                ']' -> {
                    pos++
                    skipWhitespace()
                    return if (pos == input.length) result else null
                }
                else -> return null
            }
        }
    }

    private fun parseString(): String? {
        if (!consume('"')) return null
        val sb = StringBuilder()
        while (pos < input.length) {
            val ch = input[pos++]
            when (ch) {
                '"' -> return sb.toString()
                '\\' -> {
                    val escaped = parseEscape() ?: return null
                    sb.append(escaped)
                }
                else -> sb.append(ch)
            }
        }
        return null
    }

    private fun parseEscape(): Char? {
        if (pos >= input.length) return null
        return when (val esc = input[pos++]) {
            '"' -> '"'
            '\\' -> '\\'
            '/' -> '/'
            'b' -> '\b'
            'f' -> '\u000C'
            'n' -> '\n'
            'r' -> '\r'
            't' -> '\t'
            'u' -> parseUnicodeEscape()
            else -> null
        }
    }

    private fun parseUnicodeEscape(): Char? {
        if (pos + UNICODE_HEX_LEN > input.length) return null
        val hex = input.substring(pos, pos + UNICODE_HEX_LEN)
        val code = hex.toIntOrNull(HEX_RADIX) ?: return null
        pos += UNICODE_HEX_LEN
        return code.toChar()
    }

    private fun skipWhitespace() {
        while (pos < input.length && input[pos].isWhitespace()) {
            pos++
        }
    }

    private fun peek(): Char? = if (pos < input.length) input[pos] else null

    private fun consume(expected: Char): Boolean {
        if (peek() != expected) return false
        pos++
        return true
    }

    companion object {
        private const val UNICODE_HEX_LEN = 4
        private const val HEX_RADIX = 16
    }
}
