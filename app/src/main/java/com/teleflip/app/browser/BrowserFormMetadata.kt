package com.teleflip.app.browser

/** Kind of DOM element inspected by [BrowserFocusIndexer]. */
enum class BrowserElementKind {
    ACTION,
    TEXT,
    TEXTAREA,
    SELECT,
    CONTENTEDITABLE,
}

/** A single enabled `<option>` inside an HTML `<select>` element. */
data class BrowserSelectOption(
    val index: Int,
    val label: String,
    val selected: Boolean,
)

/** Structured metadata returned by `window.__teleflip.inspect(index)`. */
data class BrowserFormElement(
    val kind: BrowserElementKind,
    val inputType: String = "",
    val label: String = "",
    val value: String = "",
    val selectedIndex: Int = -1,
    val options: List<BrowserSelectOption> = emptyList(),
    val multiple: Boolean = false,
    val min: String = "",
    val max: String = "",
    val step: String = "",
    val targetToken: String = "",
)

/** Typed keypad input profile for [com.teleflip.app.ui.KeypadTextDialog]. */
enum class KeypadInputType {
    TEXT,
    INTEGER,
    DECIMAL,
    PHONE,
}

/** Configuration passed to [com.teleflip.app.ui.KeypadTextDialog]. */
data class KeypadInputConfig(
    val title: String,
    val initialValue: String,
    val secret: Boolean,
    val numeric: Boolean,
    val inputType: KeypadInputType = if (numeric) KeypadInputType.INTEGER else KeypadInputType.TEXT,
    val preferLowercase: Boolean = false,
    val multiline: Boolean = false,
    val hint: String = "",
)

/** Native action to take when a focused DOM element is activated in link-jump mode. */
sealed class BrowserFormAction {
    data object Click : BrowserFormAction()

    data class OpenTextDialog(
        val config: KeypadInputConfig,
    ) : BrowserFormAction()

    data class OpenSelectDialog(
        val title: String,
        val options: List<BrowserSelectOption>,
        val initialPage: Int,
        val multiple: Boolean = false,
    ) : BrowserFormAction()
}

/**
 * Pure-Kotlin JSON parser, element classifier, and JavaScript escaping helpers
 * for bridging web form controls to native keypad dialogs.
 *
 * Kept free of Android and `org.json` dependencies so pure JUnit tests run
 * directly on the JVM without Robolectric.
 */
object BrowserFormParser {
    /**
     * Parses the raw string returned by `WebView.evaluateJavascript("window.__teleflip.inspect(i)")`.
     * Accepts either a double-encoded JSON string (normal `evaluateJavascript` output)
     * or a raw JSON object string. Returns `null` on blank, `"null"`, or malformed input.
     */
    fun parseMetadata(rawJsResult: String?): BrowserFormElement? {
        if (rawJsResult.isNullOrBlank()) return null
        val trimmed = rawJsResult.trim()
        if (trimmed == "null" || trimmed == "undefined") return null

        val unwrapped =
            when (val top = MiniJsonReader(trimmed).readRoot()) {
                is String -> MiniJsonReader(top.trim()).readRoot()
                else -> top
            }
        val map = unwrapped as? Map<*, *> ?: return null
        return buildFormElement(map)
    }

    /** Classifies parsed [element] metadata into a native click or dialog action. */
    fun classify(element: BrowserFormElement?): BrowserFormAction {
        if (element == null || element.kind == BrowserElementKind.ACTION) {
            return BrowserFormAction.Click
        }
        return when (element.kind) {
            BrowserElementKind.ACTION -> BrowserFormAction.Click
            BrowserElementKind.TEXT,
            BrowserElementKind.TEXTAREA,
            BrowserElementKind.CONTENTEDITABLE,
            -> classifyTextInput(element)
            BrowserElementKind.SELECT -> classifySelect(element)
        }
    }

    /** Formats a `<select>` option label, prefixing the currently selected item with `✓ `. */
    fun formatOptionLabel(option: BrowserSelectOption): String {
        val label = option.label.ifBlank { "Option ${option.index + 1}" }
        return if (option.selected) "✓ $label" else label
    }

    /**
     * Normalizes user-entered values for specialized HTML5 `<input>` types before
     * writing them back to the DOM. Returns an empty string as-is to allow clearing
     * optional fields, and leaves non-HTML5 text/textarea/contenteditable values untouched.
     */
    fun normalizeInputValue(
        element: BrowserFormElement?,
        rawValue: String,
    ): String {
        if (element == null || element.kind != BrowserElementKind.TEXT) return rawValue
        val type = element.inputType.lowercase()
        if (type !in SPECIALIZED_HTML5_TYPES) return rawValue
        val trimmed = rawValue.trim()
        if (trimmed.isEmpty()) return ""
        return when (type) {
            "color" -> normalizeColorValue(trimmed)
            "datetime-local" -> trimmed.replace(WHITESPACE_REGEX, "T").replace('t', 'T')
            "week" -> trimmed.replace('w', 'W')
            "range" -> normalizeRangeValue(trimmed, element.min, element.max)
            else -> trimmed
        }
    }

    /**
     * Serializes [value] into a safely quoted JavaScript / JSON string literal so
     * quotes, backslashes, newlines, or script tags cannot inject JavaScript.
     */
    fun quoteJsString(value: String): String {
        val sb = StringBuilder(value.length + 2)
        sb.append('"')
        for (ch in value) {
            appendEscapedChar(sb, ch)
        }
        sb.append('"')
        return sb.toString()
    }

    /** Builds the JS call that writes a quoted value to element [index] or pinned [targetToken]. */
    fun buildSetValueScript(
        index: Int,
        quotedValue: String,
        targetToken: String = "",
    ): String = "window.__teleflip.setValue(${formatTargetArg(index, targetToken)}, $quotedValue)"

    /** Builds the JS call that selects [optionIndex] on `<select>` element [index] or pinned [targetToken]. */
    fun buildSelectOptionScript(
        index: Int,
        optionIndex: Int,
        targetToken: String = "",
    ): String = "window.__teleflip.selectOption(${formatTargetArg(index, targetToken)}, $optionIndex)"

    /** Builds the JS call that sets multiple selected [optionIndices] on `<select multiple>`. */
    fun buildSetSelectedOptionsScript(
        index: Int,
        optionIndices: List<Int>,
        targetToken: String = "",
    ): String = "window.__teleflip.setSelectedOptions(${formatTargetArg(index, targetToken)}, [${optionIndices.joinToString(", ")}])"

    /** Builds the JS call that releases a pinned DOM reference for [targetToken]. */
    fun buildClearTargetScript(targetToken: String): String {
        return "window.__teleflip && window.__teleflip.clearTarget && window.__teleflip.clearTarget(${quoteJsString(targetToken)})"
    }
}

private const val OPTIONS_PAGE_SIZE = 9
private const val HEX_RADIX = 16
private const val CONTROL_CHAR_LIMIT = 0x20
private const val UNICODE_PAD_LENGTH = 4

private val ACTION_INPUT_TYPES =
    setOf("button", "submit", "reset", "image", "checkbox", "radio", "file", "hidden")

private val SPECIALIZED_HTML5_TYPES =
    setOf("date", "time", "datetime-local", "month", "week", "range", "color")

private val HEX_6_REGEX = Regex("^[0-9a-fA-F]{6}$")
private val HASH_HEX_6_REGEX = Regex("^#[0-9a-fA-F]{6}$")
private val WHITESPACE_REGEX = Regex("\\s+")

private fun formatTargetArg(
    index: Int,
    targetToken: String,
): String = if (targetToken.isNotBlank()) BrowserFormParser.quoteJsString(targetToken) else index.toString()

private fun normalizeColorValue(trimmed: String): String =
    when {
        HEX_6_REGEX.matches(trimmed) -> "#${trimmed.lowercase()}"
        HASH_HEX_6_REGEX.matches(trimmed) -> trimmed.lowercase()
        else -> trimmed
    }

private fun normalizeRangeValue(
    trimmed: String,
    minRaw: String,
    maxRaw: String,
): String {
    val parsed = trimmed.toDoubleOrNull() ?: return trimmed
    val minVal = minRaw.toDoubleOrNull()
    val maxVal = maxRaw.toDoubleOrNull()
    val boundsValid = minVal == null || maxVal == null || minVal <= maxVal
    var clamped = parsed
    if (boundsValid) {
        if (minVal != null && clamped < minVal) clamped = minVal
        if (maxVal != null && clamped > maxVal) clamped = maxVal
    }
    return if (clamped == clamped.toLong().toDouble()) {
        clamped.toLong().toString()
    } else {
        clamped.toBigDecimal().stripTrailingZeros().toPlainString()
    }
}

private fun buildFormElement(map: Map<*, *>): BrowserFormElement {
    val rawKind = (map["kind"] as? String).orEmpty().trim().lowercase()
    val inputType = (map["inputType"] as? String).orEmpty().trim().lowercase()
    val kind =
        when (rawKind) {
            "text" -> if (inputType in ACTION_INPUT_TYPES) BrowserElementKind.ACTION else BrowserElementKind.TEXT
            "textarea" -> BrowserElementKind.TEXTAREA
            "select" -> BrowserElementKind.SELECT
            "contenteditable" -> BrowserElementKind.CONTENTEDITABLE
            else -> BrowserElementKind.ACTION
        }
    val label = (map["label"] as? String).orEmpty().trim()
    val value = (map["value"] as? String).orEmpty()
    val selectedIndex = (map["selectedIndex"] as? Number)?.toInt() ?: -1
    val options = parseSelectOptions(map["options"] as? List<*>)
    val multiple = map["multiple"] == true
    val min = (map["min"] as? String).orEmpty().trim()
    val max = (map["max"] as? String).orEmpty().trim()
    val step = (map["step"] as? String).orEmpty().trim()
    val targetToken = (map["targetToken"] as? String).orEmpty().trim()
    return BrowserFormElement(
        kind = kind,
        inputType = inputType,
        label = label,
        value = value,
        selectedIndex = selectedIndex,
        options = options,
        multiple = multiple,
        min = min,
        max = max,
        step = step,
        targetToken = targetToken,
    )
}

private fun classifyTextInput(element: BrowserFormElement): BrowserFormAction.OpenTextDialog {
    val type = element.inputType.lowercase()
    val isInput = element.kind == BrowserElementKind.TEXT
    val secret = isInput && type == "password"
    val inputType =
        when {
            isInput && type == "tel" -> KeypadInputType.PHONE
            isInput && (type == "number" || type == "range") -> KeypadInputType.DECIMAL
            else -> KeypadInputType.TEXT
        }
    val numeric = inputType != KeypadInputType.TEXT
    val preferLowercase = isInput && (type == "email" || type == "url" || type == "color" || type == "password")
    val multiline = element.kind == BrowserElementKind.TEXTAREA || element.kind == BrowserElementKind.CONTENTEDITABLE
    val title = element.label.ifBlank { defaultInputTitle(element.kind, type) }
    val hint = if (isInput) formatInputHint(type, element.min, element.max, element.step) else ""
    return BrowserFormAction.OpenTextDialog(
        KeypadInputConfig(
            title = title,
            initialValue = element.value,
            secret = secret,
            numeric = numeric,
            inputType = inputType,
            preferLowercase = preferLowercase,
            multiline = multiline,
            hint = hint,
        ),
    )
}

private fun formatInputHint(
    inputType: String,
    min: String,
    max: String,
    step: String,
): String =
    when (inputType) {
        "date" -> "YYYY-MM-DD"
        "time" -> "HH:MM"
        "datetime-local" -> "YYYY-MM-DDTHH:MM"
        "month" -> "YYYY-MM"
        "week" -> "YYYY-Www"
        "color" -> "#RRGGBB"
        "range" -> formatRangeHint(min, max, step)
        else -> ""
    }

private fun formatRangeHint(
    min: String,
    max: String,
    step: String,
): String {
    val bounds =
        when {
            min.isNotEmpty() && max.isNotEmpty() -> "$min–$max"
            min.isNotEmpty() -> "Min $min"
            max.isNotEmpty() -> "Max $max"
            else -> "0–100"
        }
    return if (step.isNotEmpty()) "$bounds (step $step)" else bounds
}

private fun classifySelect(element: BrowserFormElement): BrowserFormAction {
    if (element.options.isEmpty()) return BrowserFormAction.Click
    val title = element.label.ifBlank { "Select option" }
    val selectedPos = element.options.indexOfFirst { it.selected }.coerceAtLeast(0)
    val initialPage = selectedPos / OPTIONS_PAGE_SIZE
    return BrowserFormAction.OpenSelectDialog(
        title = title,
        options = element.options,
        initialPage = initialPage,
        multiple = element.multiple,
    )
}

private fun appendEscapedChar(
    sb: StringBuilder,
    ch: Char,
) {
    when (ch) {
        '\\' -> sb.append("\\\\")
        '"' -> sb.append("\\\"")
        '\b' -> sb.append("\\b")
        '\u000C' -> sb.append("\\f")
        '\n' -> sb.append("\\n")
        '\r' -> sb.append("\\r")
        '\t' -> sb.append("\\t")
        '<' -> sb.append("\\u003c")
        '>' -> sb.append("\\u003e")
        '\u2028' -> sb.append("\\u2028")
        '\u2029' -> sb.append("\\u2029")
        else -> {
            if (ch.code < CONTROL_CHAR_LIMIT) {
                val hex = ch.code.toString(HEX_RADIX).padStart(UNICODE_PAD_LENGTH, '0')
                sb.append("\\u").append(hex)
            } else {
                sb.append(ch)
            }
        }
    }
}

private fun parseSelectOptions(rawOptions: List<*>?): List<BrowserSelectOption> {
    if (rawOptions == null) return emptyList()
    val result = mutableListOf<BrowserSelectOption>()
    for (entry in rawOptions) {
        val optMap = entry as? Map<*, *> ?: continue
        if (optMap["disabled"] == true) continue
        val index = (optMap["index"] as? Number)?.toInt() ?: continue
        val label = (optMap["label"] as? String).orEmpty().trim()
        val selected = optMap["selected"] == true
        result.add(BrowserSelectOption(index = index, label = label, selected = selected))
    }
    return result
}

private val DEFAULT_INPUT_TITLES =
    mapOf(
        "password" to "Password",
        "number" to "Number",
        "tel" to "Number",
        "search" to "Search",
        "email" to "Email",
        "url" to "URL",
        "date" to "Date",
        "time" to "Time",
        "datetime-local" to "Date & Time",
        "month" to "Month",
        "week" to "Week",
        "range" to "Range",
        "color" to "Color",
    )

private fun defaultInputTitle(
    kind: BrowserElementKind,
    inputType: String,
): String {
    if (kind != BrowserElementKind.TEXT) return "Text"
    return DEFAULT_INPUT_TITLES[inputType] ?: "Text"
}

/** Minimal recursive-descent JSON reader with zero external dependencies. */
private class MiniJsonReader(
    private val input: String,
) {
    private var pos = 0

    fun readRoot(): Any? {
        skipWhitespace()
        if (pos >= input.length) return null
        val value = readValue() ?: return null
        skipWhitespace()
        return if (pos == input.length) value else null
    }

    private fun readValue(): Any? {
        skipWhitespace()
        if (pos >= input.length) return null
        return when (input[pos]) {
            '{' -> readObject()
            '[' -> readArray()
            '"' -> readString()
            't', 'f', 'n' -> readKeyword()
            else -> readNumber()
        }
    }

    private fun readObject(): Map<String, Any?>? {
        pos++ // '{'
        skipWhitespace()
        val map = LinkedHashMap<String, Any?>()
        if (peek() == '}') {
            pos++
            return map
        }
        while (pos < input.length) {
            skipWhitespace()
            if (peek() != '"') return null
            val key = readString() ?: return null
            skipWhitespace()
            if (peek() != ':') return null
            pos++
            val value = readValue()
            if (value == null && !lastWasNull) return null
            map[key] = value
            skipWhitespace()
            when (peek()) {
                ',' -> pos++
                '}' -> {
                    pos++
                    return map
                }
                else -> return null
            }
        }
        return null
    }

    private fun readArray(): List<Any?>? {
        pos++ // '['
        skipWhitespace()
        val list = mutableListOf<Any?>()
        if (peek() == ']') {
            pos++
            return list
        }
        while (pos < input.length) {
            val value = readValue()
            if (value == null && !lastWasNull) return null
            list.add(value)
            skipWhitespace()
            when (peek()) {
                ',' -> pos++
                ']' -> {
                    pos++
                    return list
                }
                else -> return null
            }
        }
        return null
    }

    private fun readString(): String? {
        pos++ // opening '"'
        val sb = StringBuilder()
        while (pos < input.length) {
            val ch = input[pos++]
            if (ch == '"') return sb.toString()
            if (ch == '\\') {
                val escaped = readEscape() ?: return null
                sb.append(escaped)
            } else {
                sb.append(ch)
            }
        }
        return null
    }

    private fun readEscape(): Char? {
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
            'u' -> readUnicodeEscape()
            else -> esc
        }
    }

    private fun readUnicodeEscape(): Char? {
        if (pos + UNICODE_HEX_LEN > input.length) return null
        val hex = input.substring(pos, pos + UNICODE_HEX_LEN)
        pos += UNICODE_HEX_LEN
        return hex.toIntOrNull(HEX_RADIX)?.toChar()
    }

    private var lastWasNull = false

    private fun readKeyword(): Any? {
        lastWasNull = false
        return when {
            input.startsWith("true", pos) -> {
                pos += TRUE_LEN
                true
            }
            input.startsWith("false", pos) -> {
                pos += FALSE_LEN
                false
            }
            input.startsWith("null", pos) -> {
                pos += NULL_LEN
                lastWasNull = true
                null
            }
            else -> null
        }
    }

    private fun readNumber(): Number? {
        lastWasNull = false
        val start = pos
        if (peek() == '-') pos++
        consumeDigits()
        val hasFraction = consumeFraction()
        val hasExponent = consumeExponent()
        if (pos == start) return null
        val token = input.substring(start, pos)
        return if (hasFraction || hasExponent) token.toDoubleOrNull() else token.toLongOrNull()
    }

    private fun consumeDigits() {
        while (pos < input.length && input[pos].isDigit()) pos++
    }

    private fun consumeFraction(): Boolean {
        if (peek() != '.') return false
        pos++
        consumeDigits()
        return true
    }

    private fun consumeExponent(): Boolean {
        val ch = peek()
        if (ch != 'e' && ch != 'E') return false
        pos++
        val sign = peek()
        if (sign == '+' || sign == '-') pos++
        consumeDigits()
        return true
    }

    private fun skipWhitespace() {
        while (pos < input.length && input[pos].isWhitespace()) pos++
    }

    private fun peek(): Char? = if (pos < input.length) input[pos] else null

    companion object {
        private const val HEX_RADIX = 16
        private const val UNICODE_HEX_LEN = 4
        private const val TRUE_LEN = 4
        private const val FALSE_LEN = 5
        private const val NULL_LEN = 4
    }
}
