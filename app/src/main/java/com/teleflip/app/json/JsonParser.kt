package com.teleflip.app.json

/**
 * Pure-Kotlin JSON value AST with zero Android dependencies so it runs
 * identically on Android and plain-JUnit tests.
 */
sealed interface JsonValue {
    /** Converts this value into plain Kotlin types (`Map`, `List`, `String`, `Number`, `Boolean`, or `null`). */
    fun toPlainValue(): Any?

    data class JsonObject(
        val entries: Map<String, JsonValue>,
    ) : JsonValue {
        override fun toPlainValue(): Map<String, Any?> = entries.mapValuesTo(linkedMapOf()) { it.value.toPlainValue() }
    }

    data class JsonArray(
        val items: List<JsonValue>,
    ) : JsonValue {
        override fun toPlainValue(): List<Any?> = items.map { it.toPlainValue() }
    }

    data class JsonString(
        val value: String,
    ) : JsonValue {
        override fun toPlainValue(): String = value
    }

    data class JsonNumber(
        val raw: String,
    ) : JsonValue {
        override fun toPlainValue(): Number? =
            if (raw.contains('.') || raw.contains('e') || raw.contains('E')) {
                raw.toDoubleOrNull()
            } else {
                raw.toLongOrNull() ?: raw.toDoubleOrNull()
            }
    }

    data class JsonBoolean(
        val value: Boolean,
    ) : JsonValue {
        override fun toPlainValue(): Boolean = value
    }

    data object JsonNull : JsonValue {
        override fun toPlainValue(): Any? = null
    }
}

/** Classification of strict RFC 8259 JSON parse failures. */
enum class JsonParseErrorKind {
    SYNTAX,
    DEPTH_EXCEEDED,
    DUPLICATE_MEMBER,
    TRAILING_CONTENT,
}

/**
 * Thrown by [JsonParser.parse] when input violates strict RFC 8259 JSON,
 * exceeds the container nesting limit, contains duplicate object keys, or has
 * trailing non-whitespace content.
 */
class JsonParseException(
    val kind: JsonParseErrorKind,
    message: String,
    val duplicateKey: String? = null,
) : Exception(message)

/**
 * Shared strict RFC 8259 pure-Kotlin JSON parser.
 *
 * Enforces container depth limits, 64-char number length limits, strict number
 * grammar, 4-hex-digit `\uXXXX` escapes, paired UTF-16 surrogates, unescaped
 * control-character rejection, duplicate-member rejection (after escape
 * decoding), and trailing-content rejection.
 */
object JsonParser {
    const val DEFAULT_MAX_DEPTH = 64
    const val DEFAULT_MAX_NUMBER_LENGTH = 64

    fun parse(
        text: String,
        maxDepth: Int = DEFAULT_MAX_DEPTH,
    ): JsonValue = StrictJsonReader(text, maxDepth).parse()

    fun parseOrNull(
        text: String,
        maxDepth: Int = DEFAULT_MAX_DEPTH,
    ): JsonValue? =
        try {
            parse(text, maxDepth)
        } catch (_: JsonParseException) {
            null
        }
}

private class StrictJsonReader(
    private val text: String,
    private val maxDepth: Int,
) {
    private var pos = 0

    fun parse(): JsonValue {
        skipWhitespace()
        val value = parseValue(depth = 0)
        skipWhitespace()
        if (pos != text.length) {
            throw JsonParseException(JsonParseErrorKind.TRAILING_CONTENT, "Unexpected data after JSON value")
        }
        return value
    }

    private fun parseValue(depth: Int): JsonValue {
        if (pos >= text.length) {
            throw JsonParseException(JsonParseErrorKind.SYNTAX, "Unexpected end of JSON")
        }
        return when (val ch = text[pos]) {
            '{' -> parseObject(depth)
            '[' -> parseArray(depth)
            '"' -> JsonValue.JsonString(parseString())
            't' -> parseLiteral("true", JsonValue.JsonBoolean(true))
            'f' -> parseLiteral("false", JsonValue.JsonBoolean(false))
            'n' -> parseLiteral("null", JsonValue.JsonNull)
            else -> {
                if (ch == '-' || ch in '0'..'9') {
                    parseNumber()
                } else {
                    throw JsonParseException(JsonParseErrorKind.SYNTAX, "Unexpected character in JSON")
                }
            }
        }
    }

    private fun parseObject(depth: Int): JsonValue.JsonObject {
        if (depth >= maxDepth) {
            throw JsonParseException(JsonParseErrorKind.DEPTH_EXCEEDED, "JSON is nested too deep")
        }
        pos++
        val entries = linkedMapOf<String, JsonValue>()
        skipWhitespace()
        if (consume('}')) return JsonValue.JsonObject(entries)
        while (true) {
            skipWhitespace()
            if (pos >= text.length || text[pos] != '"') {
                throw JsonParseException(JsonParseErrorKind.SYNTAX, "Expected a key in JSON object")
            }
            val key = parseString()
            skipWhitespace()
            if (!consume(':')) {
                throw JsonParseException(JsonParseErrorKind.SYNTAX, "Expected ':' in JSON object")
            }
            skipWhitespace()
            if (entries.containsKey(key)) {
                throw JsonParseException(
                    kind = JsonParseErrorKind.DUPLICATE_MEMBER,
                    message = "Duplicate member in JSON object",
                    duplicateKey = key,
                )
            }
            entries[key] = parseValue(depth + 1)
            skipWhitespace()
            if (consume('}')) return JsonValue.JsonObject(entries)
            if (!consume(',')) {
                throw JsonParseException(JsonParseErrorKind.SYNTAX, "Expected ',' or '}' in JSON object")
            }
        }
    }

    private fun parseArray(depth: Int): JsonValue.JsonArray {
        if (depth >= maxDepth) {
            throw JsonParseException(JsonParseErrorKind.DEPTH_EXCEEDED, "JSON is nested too deep")
        }
        pos++
        val items = mutableListOf<JsonValue>()
        skipWhitespace()
        if (consume(']')) return JsonValue.JsonArray(items)
        while (true) {
            skipWhitespace()
            items.add(parseValue(depth + 1))
            skipWhitespace()
            if (consume(']')) return JsonValue.JsonArray(items)
            if (!consume(',')) {
                throw JsonParseException(JsonParseErrorKind.SYNTAX, "Expected ',' or ']' in JSON array")
            }
        }
    }

    private fun parseString(): String {
        pos++
        val start = pos
        while (pos < text.length) {
            val ch = text[pos]
            when {
                ch == '"' -> {
                    val value = text.substring(start, pos)
                    pos++
                    return requirePairedSurrogates(value)
                }
                ch == '\\' -> return parseEscapedString(start, pos)
                ch.code < CONTROL_CHAR_LIMIT -> {
                    throw JsonParseException(JsonParseErrorKind.SYNTAX, "Unescaped control character in JSON string")
                }
                else -> pos++
            }
        }
        throw JsonParseException(JsonParseErrorKind.SYNTAX, "Unterminated JSON string")
    }

    private fun parseEscapedString(
        start: Int,
        firstEscape: Int,
    ): String {
        val endQuote = findClosingQuote(firstEscape)
        val out = StringBuilder(endQuote - start)
        if (firstEscape > start) {
            out.append(text, start, firstEscape)
        }
        pos = firstEscape
        var runStart = pos
        while (pos < endQuote) {
            val ch = text[pos]
            if (ch == '\\') {
                if (pos > runStart) out.append(text, runStart, pos)
                pos++
                out.append(parseEscape())
                runStart = pos
            } else {
                if (ch.code < CONTROL_CHAR_LIMIT) {
                    throw JsonParseException(JsonParseErrorKind.SYNTAX, "Unescaped control character in JSON string")
                }
                pos++
            }
        }
        if (pos > runStart) out.append(text, runStart, pos)
        pos = endQuote + 1
        return requirePairedSurrogates(out.toString())
    }

    private fun findClosingQuote(from: Int): Int {
        var i = from
        while (i < text.length) {
            val ch = text[i]
            when {
                ch == '"' -> return i
                ch == '\\' -> i += 2
                ch.code < CONTROL_CHAR_LIMIT -> {
                    throw JsonParseException(JsonParseErrorKind.SYNTAX, "Unescaped control character in JSON string")
                }
                else -> i++
            }
        }
        throw JsonParseException(JsonParseErrorKind.SYNTAX, "Unterminated JSON string")
    }

    private fun parseEscape(): Char {
        if (pos >= text.length) {
            throw JsonParseException(JsonParseErrorKind.SYNTAX, "Unterminated JSON escape")
        }
        return when (val esc = text[pos++]) {
            '"' -> '"'
            '\\' -> '\\'
            '/' -> '/'
            'b' -> '\b'
            'f' -> '\u000C'
            'n' -> '\n'
            'r' -> '\r'
            't' -> '\t'
            'u' -> parseUnicodeEscape()
            else -> throw JsonParseException(JsonParseErrorKind.SYNTAX, "Bad escape in JSON string: \\$esc")
        }
    }

    private fun parseUnicodeEscape(): Char {
        if (pos + UNICODE_HEX_DIGITS > text.length) {
            throw JsonParseException(JsonParseErrorKind.SYNTAX, "Bad unicode escape in JSON string")
        }
        val hex = text.substring(pos, pos + UNICODE_HEX_DIGITS)
        if (!hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) {
            throw JsonParseException(JsonParseErrorKind.SYNTAX, "Bad unicode escape in JSON string")
        }
        pos += UNICODE_HEX_DIGITS
        return hex.toInt(HEX_RADIX).toChar()
    }

    private fun requirePairedSurrogates(value: String): String {
        var i = 0
        while (i < value.length) {
            val ch = value[i]
            when {
                ch.isHighSurrogate() -> {
                    if (i + 1 >= value.length || !value[i + 1].isLowSurrogate()) {
                        throw JsonParseException(JsonParseErrorKind.SYNTAX, "Unpaired surrogate in JSON string")
                    }
                    i += 2
                }
                ch.isLowSurrogate() -> {
                    throw JsonParseException(JsonParseErrorKind.SYNTAX, "Unpaired surrogate in JSON string")
                }
                else -> i++
            }
        }
        return value
    }

    private fun parseNumber(): JsonValue.JsonNumber {
        val start = pos
        consume('-')
        parseNumberIntPart()
        if (consume('.')) requireDigits()
        parseNumberExponent()
        if (pos - start > JsonParser.DEFAULT_MAX_NUMBER_LENGTH) {
            throw JsonParseException(JsonParseErrorKind.SYNTAX, "Number in JSON is too long")
        }
        return JsonValue.JsonNumber(text.substring(start, pos))
    }

    private fun parseNumberIntPart() {
        when {
            pos < text.length && text[pos] == '0' -> {
                pos++
                if (pos < text.length && text[pos] in '0'..'9') {
                    throw JsonParseException(JsonParseErrorKind.SYNTAX, "Bad number in JSON")
                }
            }
            pos < text.length && text[pos] in '1'..'9' -> skipDigits()
            else -> throw JsonParseException(JsonParseErrorKind.SYNTAX, "Bad number in JSON")
        }
    }

    private fun parseNumberExponent() {
        if (pos >= text.length || (text[pos] != 'e' && text[pos] != 'E')) return
        pos++
        if (pos < text.length && (text[pos] == '+' || text[pos] == '-')) pos++
        requireDigits()
    }

    private fun skipDigits() {
        while (pos < text.length && text[pos] in '0'..'9') pos++
    }

    private fun requireDigits() {
        val digitsStart = pos
        skipDigits()
        if (pos == digitsStart) {
            throw JsonParseException(JsonParseErrorKind.SYNTAX, "Bad number in JSON")
        }
    }

    private fun parseLiteral(
        literal: String,
        value: JsonValue,
    ): JsonValue {
        if (!text.startsWith(literal, pos)) {
            throw JsonParseException(JsonParseErrorKind.SYNTAX, "Bad literal in JSON")
        }
        pos += literal.length
        return value
    }

    private fun skipWhitespace() {
        while (pos < text.length && text[pos] in " \t\r\n") pos++
    }

    private fun consume(expected: Char): Boolean {
        if (pos < text.length && text[pos] == expected) {
            pos++
            return true
        }
        return false
    }

    private companion object {
        const val CONTROL_CHAR_LIMIT = 0x20
        const val UNICODE_HEX_DIGITS = 4
        const val HEX_RADIX = 16
    }
}
