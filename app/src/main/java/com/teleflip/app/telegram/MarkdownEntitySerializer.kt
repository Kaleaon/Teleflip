package com.teleflip.app.telegram

import com.teleflip.app.model.MessageFormatting

/**
 * Serializes plain text and UTF-16 [MessageFormatting] spans into Telegram
 * MarkdownV2 syntax so editing a formatted message or caption preserves its
 * existing styles when re-parsed by TDLib.
 */
object MarkdownEntitySerializer {
    private val MARKDOWN_V2_SPECIAL_CHARS =
        setOf('\\', '_', '*', '[', ']', '(', ')', '~', '`', '>', '#', '+', '-', '=', '|', '{', '}', '.', '!')

    private val SUPPORTED_KINDS =
        setOf("bold", "italic", "underline", "strike", "code", "spoiler", "url")

    private data class Span(
        val start: Int,
        val end: Int,
        val kind: String,
        val url: String,
    )

    fun serialize(
        text: String,
        formatting: List<MessageFormatting>,
    ): String {
        if (text.isEmpty() || formatting.isEmpty()) return text
        val validSpans = collectValidSpans(text, formatting)
        if (validSpans.isEmpty()) return text
        return renderRange(text, 0, text.length, validSpans, insideCode = false)
    }

    private fun collectValidSpans(
        text: String,
        formatting: List<MessageFormatting>,
    ): List<Span> {
        val textLen = text.length.toLong()
        return formatting.mapNotNull { entity ->
            if (entity.kind !in SUPPORTED_KINDS) return@mapNotNull null
            val start = entity.offset.toLong()
            val end = start + entity.length
            if (start < 0L || entity.length <= 0 || end > textLen) return@mapNotNull null
            val startInt = entity.offset
            val endInt = end.toInt()
            if (entity.kind == "url") {
                val spannedText = text.substring(startInt, endInt)
                if (entity.url.isBlank() || entity.url == spannedText) return@mapNotNull null
            }
            Span(startInt, endInt, entity.kind, entity.url)
        }.sortedWith(
            compareBy<Span> { it.start }
                .thenByDescending { it.end }
                .thenBy { outerPriority(it.kind) },
        )
    }

    private fun outerPriority(kind: String): Int =
        when (kind) {
            "spoiler" -> 0
            "url" -> 1
            "bold" -> 2
            "italic" -> 3
            "underline" -> 4
            "strike" -> 5
            "code" -> 6
            else -> 7
        }

    private fun renderRange(
        text: String,
        rangeStart: Int,
        rangeEnd: Int,
        spans: List<Span>,
        insideCode: Boolean,
    ): String {
        if (rangeStart >= rangeEnd) return ""
        val sb = StringBuilder()
        var cursor = rangeStart
        var index = 0
        while (index < spans.size) {
            val span = spans[index]
            if (span.start < cursor || span.end > rangeEnd) {
                index++
                continue
            }
            if (span.start > cursor) {
                sb.append(escapeSegment(text.substring(cursor, span.start), insideCode))
            }
            val children = mutableListOf<Span>()
            var nextIndex = index + 1
            while (nextIndex < spans.size && spans[nextIndex].start < span.end) {
                val candidate = spans[nextIndex]
                if (candidate.end <= span.end) {
                    children.add(candidate)
                }
                nextIndex++
            }
            sb.append(renderSpan(text, span, children, insideCode))
            cursor = span.end
            index = nextIndex
        }
        if (cursor < rangeEnd) {
            sb.append(escapeSegment(text.substring(cursor, rangeEnd), insideCode))
        }
        return sb.toString()
    }

    private fun renderSpan(
        text: String,
        span: Span,
        children: List<Span>,
        insideCode: Boolean,
    ): String {
        if (insideCode) {
            return escapeCode(text.substring(span.start, span.end))
        }
        if (span.kind == "code") {
            val raw = text.substring(span.start, span.end)
            val escaped = escapeCode(raw)
            return if (raw.contains('\n')) "```\n$escaped\n```" else "`$escaped`"
        }
        val inner = renderRange(text, span.start, span.end, children, insideCode = false)
        return when (span.kind) {
            "bold" -> "*$inner*"
            "italic" -> "_${inner}_"
            "underline" -> "__${inner}__"
            "strike" -> "~$inner~"
            "spoiler" -> "||$inner||"
            "url" -> "[$inner](${escapeUrl(span.url)})"
            else -> inner
        }
    }

    private fun escapeSegment(
        segment: String,
        insideCode: Boolean,
    ): String = if (insideCode) escapeCode(segment) else escapeMarkdownV2(segment)

    private fun escapeMarkdownV2(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) {
            if (ch in MARKDOWN_V2_SPECIAL_CHARS) sb.append('\\')
            sb.append(ch)
        }
        return sb.toString()
    }

    private fun escapeCode(text: String): String {
        val sb = StringBuilder(text.length)
        for (ch in text) {
            if (ch == '\\' || ch == '`') sb.append('\\')
            sb.append(ch)
        }
        return sb.toString()
    }

    private fun escapeUrl(url: String): String {
        val sb = StringBuilder(url.length)
        for (ch in url) {
            if (ch == '\\' || ch == ')') sb.append('\\')
            sb.append(ch)
        }
        return sb.toString()
    }
}
