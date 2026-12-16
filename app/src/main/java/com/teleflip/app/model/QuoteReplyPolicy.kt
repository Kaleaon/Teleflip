package com.teleflip.app.model

/**
 * A single selectable passage extracted from a message for partial-quote replies.
 *
 * [position] is the 0-based UTF-16 code-unit offset of [text] within the original
 * message text or media caption, matching TDLib's `TdApi.InputTextQuote.position`.
 */
data class QuoteChunk(
    val text: String,
    val position: Int,
)

/**
 * Pure-Kotlin segmentation and clamping policy for partial-quote replies.
 *
 * Splits a message's text or media caption into trimmed line and sentence chunks,
 * recording exact UTF-16 start offsets and clamping each chunk to TDLib's 1024-char
 * `InputTextQuote` limit without splitting surrogate pairs.
 */
object QuoteReplyPolicy {
    const val MAX_QUOTE_LENGTH = 1024
    const val PICKER_LABEL_MAX_CHARS = 72

    fun extractSourceText(msg: MessageModel): String =
        when (msg.mediaType) {
            MediaType.NONE -> msg.text.ifBlank { msg.mediaCaption }
            in NON_QUOTABLE_MEDIA_TYPES -> ""
            else -> msg.mediaCaption
        }

    fun canQuoteMessage(msg: MessageModel): Boolean = extractSourceText(msg).isNotBlank()

    fun extractChunks(sourceText: String): List<QuoteChunk> {
        if (sourceText.isBlank()) return emptyList()
        val chunks = mutableListOf<QuoteChunk>()
        var lineStart = 0
        val length = sourceText.length
        while (lineStart < length) {
            var lineEnd = lineStart
            while (lineEnd < length && sourceText[lineEnd] != '\n' && sourceText[lineEnd] != '\r') {
                lineEnd++
            }
            extractLineSentences(sourceText, lineStart, lineEnd, chunks)
            val isCr = lineEnd < length && sourceText[lineEnd] == '\r'
            lineStart = lineEnd + 1
            if (isCr && lineStart < length && sourceText[lineStart] == '\n') {
                lineStart++
            }
        }
        return chunks
    }

    fun clampQuoteText(text: String): String {
        if (text.length <= MAX_QUOTE_LENGTH) return text
        var end = MAX_QUOTE_LENGTH
        if (end > 0 && text[end - 1].isHighSurrogate()) {
            end--
        }
        return text.substring(0, end)
    }

    fun formatMenuLabel(
        chunk: QuoteChunk,
        maxChars: Int = PICKER_LABEL_MAX_CHARS,
    ): String {
        val collapsed = chunk.text.replace(Regex("""\s+"""), " ").trim()
        val limit = maxChars.coerceAtLeast(2)
        return if (collapsed.length > limit) {
            collapsed.substring(0, limit - 1).trimEnd() + "…"
        } else {
            collapsed
        }
    }

    fun formatReplyBarPreview(
        senderName: String,
        quote: QuoteChunk,
    ): String {
        val collapsed = quote.text.replace(Regex("""\s+"""), " ").trim()
        return "↩ Quote $senderName: \"$collapsed\""
    }
}

private val NON_QUOTABLE_MEDIA_TYPES =
    setOf(
        MediaType.LOCATION,
        MediaType.STICKER,
        MediaType.POLL,
        MediaType.CONTACT,
        MediaType.INVOICE,
        MediaType.PAYMENT_RECEIPT,
        MediaType.PREMIUM_GIFT_CODE,
    )
private val SENTENCE_ENDERS = setOf('.', '!', '?', '…', '。', '！', '？')
private val CLOSING_PUNCTUATION = setOf('"', '\'', '”', '’', ')', ']')

private fun extractLineSentences(
    source: String,
    lineStart: Int,
    lineEnd: Int,
    out: MutableList<QuoteChunk>,
) {
    val trimmedBounds = trimRange(source, lineStart, lineEnd) ?: return
    var chunkStart = trimmedBounds.first
    val endBound = trimmedBounds.second
    var cursor = chunkStart
    while (cursor < endBound) {
        if (source[cursor] in SENTENCE_ENDERS) {
            val boundaryEnd = advancePastSentenceEnd(source, cursor, endBound)
            if (boundaryEnd < endBound && source[boundaryEnd].isWhitespace()) {
                emitChunk(source, chunkStart, boundaryEnd, out)
                chunkStart = skipWhitespace(source, boundaryEnd, endBound)
                cursor = chunkStart
                continue
            }
            cursor = boundaryEnd
        } else {
            cursor++
        }
    }
    if (chunkStart < endBound) {
        emitChunk(source, chunkStart, endBound, out)
    }
}

private fun advancePastSentenceEnd(
    source: String,
    start: Int,
    endBound: Int,
): Int {
    var idx = start
    while (idx < endBound && source[idx] in SENTENCE_ENDERS) {
        idx++
    }
    while (idx < endBound && source[idx] in CLOSING_PUNCTUATION) {
        idx++
    }
    return idx
}

private fun skipWhitespace(
    source: String,
    start: Int,
    endBound: Int,
): Int {
    var idx = start
    while (idx < endBound && source[idx].isWhitespace()) {
        idx++
    }
    return idx
}

private fun trimRange(
    source: String,
    start: Int,
    end: Int,
): Pair<Int, Int>? {
    var s = start
    var e = end
    while (s < e && source[s].isWhitespace()) s++
    while (e > s && source[e - 1].isWhitespace()) e--
    return if (s < e) Pair(s, e) else null
}

private fun emitChunk(
    source: String,
    start: Int,
    end: Int,
    out: MutableList<QuoteChunk>,
) {
    val bounds = trimRange(source, start, end) ?: return
    val s = bounds.first
    var e = minOf(bounds.second, s + QuoteReplyPolicy.MAX_QUOTE_LENGTH)
    if (e > s && e < bounds.second && source[e - 1].isHighSurrogate()) {
        e--
    }
    if (e > s) {
        out.add(QuoteChunk(text = source.substring(s, e), position = s))
    }
}
