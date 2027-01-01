package com.teleflip.app.mcp

import java.io.FilterOutputStream
import java.io.InputStream
import java.io.InputStreamReader
import java.io.OutputStream
import java.io.Reader

internal fun parseSpeakStream(
    input: InputStream,
    audioOut: OutputStream,
    expectedId: Int? = null,
): SpeakStreamResponse {
    val source = BufferedCharSource(InputStreamReader(input, Charsets.UTF_8))
    skipWhitespaceChars(source)
    // A leading UTF-8 BOM survives the reader as U+FEFF: it
    // sent a plain-JSON reply down the SSE path and hid an
    // SSE stream's first line, so a well-formed reply read
    // as unreadable. It is transport framing, as in the
    // buffered parser; strip one, then judge the reply.
    if (source.peek() == '\uFEFF'.code) {
        source.read()
        skipWhitespaceChars(source)
    }
    val first = source.peek()
    if (first == -1) return SpeakStreamResponse.EmptyReply
    if (first == '{'.code) {
        return tryParseSpeakEnvelope(source, audioOut, expectedId) ?: SpeakStreamResponse.UnreadableReply
    }
    return parseSseSpeakStream(source, audioOut, expectedId)
}

private fun parseSseSpeakStream(
    source: BufferedCharSource,
    audioOut: OutputStream,
    expectedId: Int?,
): SpeakStreamResponse {
    while (source.peek() != -1) {
        if (positionAtSsePayload(source)) {
            when (val attempt = trySseSpeakFrame(source, audioOut, expectedId)) {
                is SseFrameAttempt.Parsed -> return attempt.response
                SseFrameAttempt.Unreadable -> return SpeakStreamResponse.UnreadableReply
                SseFrameAttempt.SkipLine -> Unit
                SseFrameAttempt.SkipEvent -> continue
            }
        }
        source.skipToNextLine()
    }
    return SpeakStreamResponse.UnreadableReply
}

// True when this line is a data: line whose payload starts
// an object, with the delegate left at that '{'.
private fun positionAtSsePayload(source: BufferedCharSource): Boolean {
    skipInlineSpaces(source)
    if (!source.consumeDataPrefix()) return false
    skipInlineSpaces(source)
    // One BOM ahead of the payload is the same transport
    // framing: the buffered parser accepts it
    // (extractSseData hands the payload to parseResponse,
    // which strips one BOM), so this parser must not skip
    // the frame. A BOM anywhere else stays malformed.
    if (source.peek() == '\uFEFF'.code) {
        source.read()
        skipInlineSpaces(source)
    }
    return source.peek() == '{'.code
}

private fun skipInlineSpaces(source: BufferedCharSource) {
    while (source.peek() == ' '.code || source.peek() == '\t'.code) {
        source.read()
    }
}

private sealed interface SseFrameAttempt {
    data class Parsed(
        val response: SpeakStreamResponse,
    ) : SseFrameAttempt

    data object Unreadable : SseFrameAttempt

    data object SkipLine : SseFrameAttempt

    data object SkipEvent : SseFrameAttempt
}

private fun trySseSpeakFrame(
    source: BufferedCharSource,
    audioOut: OutputStream,
    expectedId: Int?,
): SseFrameAttempt {
    val dataSource = SseDataCharSource(source)
    val attemptOut = CountingOutputStream(audioOut)
    val parsed = tryParseSpeakEnvelope(dataSource, attemptOut, expectedId)
    if (parsed != null) return SseFrameAttempt.Parsed(parsed)
    // Audio already streamed from a frame that ultimately
    // failed cannot be taken back, so a later frame must
    // not append its audio to it and read as a clean
    // reply: the reply is unreadable and the caller
    // discards the partial output, as on any failure.
    if (attemptOut.bytesWritten > 0) return SseFrameAttempt.Unreadable
    // A frame that failed before crossing into a following
    // data: line drains only its own line, so a whole
    // frame behind it still reads; a joined run that
    // failed drains to the event's end. Either way the
    // delegate is left at a line start or at this line's
    // end, never mid-frame.
    return if (dataSource.drainAfterFailure()) SseFrameAttempt.SkipEvent else SseFrameAttempt.SkipLine
}

private fun tryParseSpeakEnvelope(
    source: CharSource,
    audioOut: OutputStream,
    expectedId: Int?,
): SpeakStreamResponse? =
    try {
        SpeakEnvelopeParser(source, audioOut, expectedId = expectedId).parseEnvelope()
    } catch (ignored: EnvelopeProtocolException) {
        null
    }

private fun drainCharSource(source: CharSource) {
    while (source.read() != -1) {
        // Consume remaining characters so the parent parser stays aligned.
    }
}

private fun skipWhitespaceChars(source: CharSource) {
    while (true) {
        when (source.peek()) {
            ' '.code, '\t'.code, '\r'.code, '\n'.code -> source.read()
            else -> return
        }
    }
}

private class CountingOutputStream(
    out: OutputStream,
) : FilterOutputStream(out) {
    var bytesWritten: Long = 0L
        private set

    override fun write(b: Int) {
        out.write(b)
        bytesWritten++
    }

    override fun write(
        b: ByteArray,
        off: Int,
        len: Int,
    ) {
        out.write(b, off, len)
        bytesWritten += len
    }
}

private class EnvelopeProtocolException(
    message: String,
) : Exception(message)

private class ToolResultProtocolException(
    message: String,
) : Exception(message)

private interface CharSource {
    fun peek(): Int

    fun read(): Int
}

private class BufferedCharSource(
    private val reader: Reader,
) : CharSource {
    private val buf = CharArray(STREAM_CHAR_BUFFER_SIZE)
    private var pos = 0
    private var len = 0
    private var eof = false

    override fun peek(): Int {
        if (pos < len) return buf[pos].code
        if (eof) return -1
        return fillAndPeek()
    }

    override fun read(): Int {
        val ch = peek()
        if (ch != -1) pos++
        return ch
    }

    fun consumeDataPrefix(): Boolean {
        for (expected in SSE_DATA_PREFIX) {
            val ch = peek()
            if (ch != expected.code) return false
            read()
        }
        return true
    }

    fun skipToNextLine() {
        while (true) {
            val ch = read()
            if (ch == -1 || ch == '\n'.code) return
            if (ch == '\r'.code) {
                if (peek() == '\n'.code) read()
                return
            }
        }
    }

    private fun fillAndPeek(): Int {
        pos = 0
        len = reader.read(buf, 0, buf.size)
        if (len <= 0) {
            len = 0
            eof = true
            return -1
        }
        return buf[0].code
    }
}

// One SSE event's data: payloads as a single character
// stream, mirroring the buffered parser's joined run
// (slice 781): SSE joins an event's data: lines with
// newlines, so a speak reply pretty-printed or split
// across data: lines is one frame, but this parser
// stopped at the first line's end and skipped it unread.
// Crossing happens only when the envelope reader actually
// reads past a line's end, and only into following data:
// lines of the same event: a blank line or [DONE] ends
// the event, an empty data: line contributes its newline,
// other field lines are skipped over. A frame complete on
// its first line therefore never pulls following frames
// in, and one that fails there drains only its own line.
private class SseDataCharSource(
    private val delegate: BufferedCharSource,
) : CharSource {
    var crossedBoundary: Boolean = false
        private set

    private var buffered = NO_CHAR
    private var eventEnded = false
    private val queued = ArrayDeque<Int>()

    override fun peek(): Int {
        if (buffered != NO_CHAR) return buffered
        buffered = readNext()
        return buffered
    }

    override fun read(): Int {
        val ch = peek()
        buffered = NO_CHAR
        return ch
    }

    // The next character without crossing into a following
    // data: line: -1 at this line's end.
    fun peekSameLine(): Int {
        if (buffered != NO_CHAR) return buffered
        queued.firstOrNull()?.let { return it }
        val ch = delegate.peek()
        return if (ch == '\n'.code || ch == '\r'.code) -1 else ch
    }

    // After a failed frame: drain this line only when the
    // frame never crossed, the whole run when it did.
    // True when the delegate already sits at a line start
    // (event end consumed), so the caller must not skip
    // another line.
    fun drainAfterFailure(): Boolean {
        if (!crossedBoundary) {
            while (peekSameLine() != -1) read()
            return false
        }
        while (read() != -1) {
            // Consume the rest of the joined run.
        }
        return true
    }

    private fun readNext(): Int {
        queued.removeFirstOrNull()?.let { return it }
        if (eventEnded) return -1
        val ch = delegate.peek()
        if (ch == -1) {
            eventEnded = true
            return -1
        }
        if (ch != '\n'.code && ch != '\r'.code) return delegate.read()
        consumeLineEnd()
        return advanceToNextPayload()
    }

    // Scan following lines for the event's next data:
    // payload. A continuation yields the joining newline;
    // the payload itself is read on the next calls.
    private fun advanceToNextPayload(): Int {
        while (true) {
            when (scanLine()) {
                LineKind.PAYLOAD -> {
                    crossedBoundary = true
                    return '\n'.code
                }
                LineKind.SKIP -> Unit
                LineKind.EVENT_END -> {
                    eventEnded = true
                    return -1
                }
            }
        }
    }

    private enum class LineKind { PAYLOAD, SKIP, EVENT_END }

    // Classify one following line, leaving the delegate at
    // the payload start (PAYLOAD), at the next line start
    // (SKIP / EVENT_END), or at end of input.
    private fun scanLine(): LineKind {
        skipInlineSpaces()
        val first = delegate.peek()
        if (first == -1) return LineKind.EVENT_END
        if (first == '\n'.code || first == '\r'.code) {
            consumeLineEnd()
            return LineKind.EVENT_END
        }
        if (!consumeDataPrefix()) {
            delegate.skipToNextLine()
            return LineKind.SKIP
        }
        skipInlineSpaces()
        return scanPayloadStart()
    }

    private fun scanPayloadStart(): LineKind {
        val first = delegate.peek()
        if (first == -1) return LineKind.EVENT_END
        if (first == '\n'.code || first == '\r'.code) {
            // An empty data: line contributes its newline
            // and does not end the event.
            consumeLineEnd()
            return LineKind.SKIP
        }
        return if (consumeDoneTerminator()) LineKind.EVENT_END else LineKind.PAYLOAD
    }

    // [DONE] ends the event and is never part of the
    // reply. Anything else starting the payload is queued
    // back for the envelope reader, unread; trailing inline
    // spaces after [DONE] are skipped in O(1) memory so a
    // long whitespace run cannot blow up the heap.
    private fun consumeDoneTerminator(): Boolean {
        var matched = 0
        for (expected in SSE_DONE_TERMINATOR) {
            if (delegate.peek() != expected.code) {
                queueDonePrefix(matched)
                return false
            }
            delegate.read()
            matched++
        }
        skipInlineSpaces()
        val next = delegate.peek()
        if (next == -1) return true
        if (next == '\n'.code || next == '\r'.code) {
            consumeLineEnd()
            return true
        }
        queueDonePrefix(matched)
        return false
    }

    private fun queueDonePrefix(length: Int) {
        for (i in 0 until length) {
            queued.addLast(SSE_DONE_TERMINATOR[i].code)
        }
    }

    private fun consumeDataPrefix(): Boolean {
        for (expected in SSE_DATA_PREFIX) {
            if (delegate.peek() != expected.code) return false
            delegate.read()
        }
        return true
    }

    private fun skipInlineSpaces() {
        while (delegate.peek() == ' '.code || delegate.peek() == '\t'.code) {
            delegate.read()
        }
    }

    private fun consumeLineEnd() {
        val ch = delegate.read()
        if (ch == '\r'.code && delegate.peek() == '\n'.code) delegate.read()
    }
}

// Decoded-string strictness mirrors parseResponse: a lone
// surrogate (a \uD800-style escape with no following
// low-surrogate escape, or a raw unpaired code unit) is not a
// character and cannot be encoded as UTF-8, and a unicode
// escape is exactly four ASCII hex digits. This source
// previously passed unpaired surrogates through into keys,
// ids, error messages, and mime types, and Character.digit
// accepted non-ASCII digits (fullwidth, Arabic-Indic) as hex,
// so escapes parseResponse rejects decoded here. Pairing is
// judged as characters stream past, so it holds even where a
// consumer truncates what it keeps (small strings, error
// text); throwParseError keeps the outer unreadable / inner
// protocol-error split.
private class JsonStringUnescapeCharSource(
    private val delegate: CharSource,
    private val isInner: Boolean,
) : CharSource {
    private var closed = false
    private var buffered = NO_CHAR
    private var pendingHighSurrogate = false

    override fun peek(): Int {
        if (buffered != NO_CHAR) return buffered
        if (closed) return -1
        buffered = readNextDecoded()
        return buffered
    }

    override fun read(): Int {
        val ch = peek()
        if (ch != -1) buffered = NO_CHAR
        return ch
    }

    private fun readNextDecoded(): Int {
        val ch = delegate.read()
        if (ch == -1) throwParseError("Unterminated JSON string")
        if (ch == '"'.code) {
            if (pendingHighSurrogate) throwParseError("Unpaired surrogate in JSON string")
            closed = true
            return -1
        }
        if (ch < CONTROL_CHAR_LIMIT) throwParseError("Unescaped control character in JSON string")
        val decoded = if (ch == '\\'.code) decodeEscape() else ch
        return checkSurrogatePairing(decoded)
    }

    private fun checkSurrogatePairing(ch: Int): Int {
        val c = ch.toChar()
        when {
            pendingHighSurrogate -> {
                if (!c.isLowSurrogate()) throwParseError("Unpaired surrogate in JSON string")
                pendingHighSurrogate = false
            }
            c.isHighSurrogate() -> pendingHighSurrogate = true
            c.isLowSurrogate() -> throwParseError("Unpaired surrogate in JSON string")
        }
        return ch
    }

    private fun decodeEscape(): Int {
        val esc = delegate.read()
        if (esc == -1) throwParseError("Unterminated JSON escape")
        return when (esc.toChar()) {
            '"' -> '"'.code
            '\\' -> '\\'.code
            '/' -> '/'.code
            'b' -> '\b'.code
            'f' -> '\u000C'.code
            'n' -> '\n'.code
            'r' -> '\r'.code
            't' -> '\t'.code
            'u' -> decodeHexEscape()
            else -> throwParseError("Bad escape in JSON string: \\${esc.toChar()}")
        }
    }

    private fun decodeHexEscape(): Int {
        var value = 0
        for (i in 0 until HEX_DIGITS) {
            val digit =
                when (val ch = delegate.read().toChar()) {
                    in '0'..'9' -> ch - '0'
                    in 'a'..'f' -> ch - 'a' + 10
                    in 'A'..'F' -> ch - 'A' + 10
                    else -> throwParseError("Bad unicode escape in JSON string")
                }
            value = (value shl 4) or digit
        }
        return value
    }

    private fun throwParseError(message: String): Nothing {
        if (isInner) throw ToolResultProtocolException(message)
        throw EnvelopeProtocolException(message)
    }
}

private class PrefixCapturingCharSource(
    private val delegate: CharSource,
    private val maxChars: Int,
) : CharSource {
    private val prefix = StringBuilder()

    override fun peek(): Int = delegate.peek()

    override fun read(): Int {
        val ch = delegate.read()
        if (ch != -1 && prefix.length < maxChars) {
            prefix.append(ch.toChar())
        }
        return ch
    }

    // Truncation never leaves a lone high surrogate behind,
    // mirroring boundedErrorDisplay: a pair straddling the
    // cap kept its high half here, which displays as
    // replacement text in the tool error. A pair ending
    // exactly at the cap ends in its low half and is kept.
    fun capturedText(): String {
        val text = prefix.toString()
        return if (text.lastOrNull()?.isHighSurrogate() == true) text.dropLast(1) else text
    }
}

private class StreamingBase64Decoder(
    private val out: OutputStream,
) {
    private val outBuf = ByteArray(STREAM_BYTE_BUFFER_SIZE)
    private var outPos = 0
    private val quantum = IntArray(BASE64_QUANTUM)
    private var qPos = 0
    private var paddingCount = 0
    private var sawPadding = false

    // Decoded byte count: an empty audio_base64 emits none,
    // and zero bytes is not speech (the buffered parser
    // throws the same way).
    var decodedBytes = 0L
        private set

    fun feed(ch: Int) {
        if (ch == '='.code) {
            if (qPos < 2 || (sawPadding && qPos == 2)) {
                throw ToolResultProtocolException(INVALID_BASE64_MESSAGE)
            }
            sawPadding = true
            paddingCount++
            quantum[qPos++] = 0
            if (qPos == BASE64_QUANTUM) {
                emitQuantum(3 - paddingCount)
                qPos = 0
            }
            return
        }
        if (sawPadding || ch >= BASE64_TABLE_SIZE) {
            throw ToolResultProtocolException(INVALID_BASE64_MESSAGE)
        }
        val decoded = BASE64_DECODE_TABLE[ch]
        if (decoded < 0) throw ToolResultProtocolException(INVALID_BASE64_MESSAGE)
        quantum[qPos++] = decoded
        if (qPos == BASE64_QUANTUM) {
            emitQuantum(3)
            qPos = 0
        }
    }

    fun finish() {
        when (qPos) {
            0 -> Unit
            1 -> throw ToolResultProtocolException(INVALID_BASE64_MESSAGE)
            2 -> emitQuantum(1)
            3 -> {
                if (sawPadding) throw ToolResultProtocolException(INVALID_BASE64_MESSAGE)
                emitQuantum(2)
            }
        }
        if (outPos > 0) {
            out.write(outBuf, 0, outPos)
            outPos = 0
        }
    }

    private fun emitQuantum(byteCount: Int) {
        val bits = (quantum[0] shl 18) or (quantum[1] shl 12) or (quantum[2] shl 6) or quantum[3]
        if (outPos + byteCount > outBuf.size) {
            out.write(outBuf, 0, outPos)
            outPos = 0
        }
        if (byteCount >= 1) outBuf[outPos++] = (bits shr 16).toByte()
        if (byteCount >= 2) outBuf[outPos++] = (bits shr 8).toByte()
        if (byteCount >= 3) outBuf[outPos++] = bits.toByte()
        decodedBytes += byteCount
    }
}

private class ResultScanState {
    var isError: Boolean = false
    var hasContent: Boolean = false
    var foundTextBlock: Boolean = false
    var foundTextField: Boolean = false
    var mimeType: String? = null
    var durationSeconds: Double? = null
    var errorText: String? = null
    var innerError: ToolResultProtocolException? = null
    var unconfirmedTextStreamed: Boolean = false
}

private class SpeakEnvelopeParser(
    private val source: CharSource,
    private val audioOut: OutputStream,
    private val isInner: Boolean = false,
    private val expectedId: Int? = null,
) {
    fun parseEnvelope(): SpeakStreamResponse {
        skipWhitespaceChars(source)
        if (!consume('{')) throw EnvelopeProtocolException("Server reply is not an object")
        var hasValidId = false
        var rpcError: SpeakStreamResponse.RpcError? = null
        var resultResponse: SpeakStreamResponse? = null
        var sawResultOrError = false
        var sawJsonrpc = false
        var sawId = false
        forEachObjectEntry { key, _ ->
            when (key) {
                // A present jsonrpc member must name exactly "2.0",
                // mirroring parseResponse (slice 739): this envelope
                // previously skipped the member unread, so a "1.0",
                // numeric, or null version streamed audio (or read
                // as an RPC error) as if it were JSON-RPC 2.0. A
                // missing member stays tolerated for plain-JSON
                // servers. The guard fires at the member's position;
                // a bad version after the result still ends the
                // envelope unreadable instead of Audio, the same
                // ordering the id check below already has.
                // A repeated jsonrpc or id member is not a response,
                // mirroring parseResponse's duplicate-member
                // rejection: this envelope judged each occurrence
                // on its own, so a doubled "2.0" passed, and a null
                // id followed by a valid one (or the reverse) read
                // as answering this request. The guard fires before
                // the repeated member's value is read, so a
                // duplicate ahead of the result streams nothing; a
                // duplicate after the result still ends the envelope
                // unreadable, the same ordering caveat the other
                // envelope guards already have.
                "jsonrpc" -> {
                    sawJsonrpc = claimEnvelopeMember(sawJsonrpc, "jsonrpc")
                    if (readOptionalString(1) != "2.0") {
                        throw EnvelopeProtocolException("Server reply is not JSON-RPC 2.0")
                    }
                }
                "id" -> {
                    sawId = claimEnvelopeMember(sawId, "id")
                    hasValidId = readEnvelopeId()
                }
                // Exactly one of result/error, once, mirroring
                // parseResponse: this envelope let a reply carrying
                // both read as the RPC error (audio already streamed
                // when result came first), and a repeated result
                // streamed its audio again over the first. The guard
                // fires before the second member is parsed, so an
                // error-then-result frame streams nothing; a
                // result-then-error frame still ends unreadable
                // instead of RpcError, the same ordering caveat the
                // jsonrpc/id/unknown-member guards already have.
                "error", "result" -> {
                    if (sawResultOrError) {
                        throw EnvelopeProtocolException("Server reply has both result and error")
                    }
                    sawResultOrError = true
                    if (key == "error") rpcError = parseErrorObject() else resultResponse = parseResultObject()
                }
                // Any other top-level member is not part of a
                // JSON-RPC response, mirroring parseResponse (slice
                // 742): this envelope previously skipped unknown
                // members unread, so a request-shaped frame carrying
                // "method"/"params" (or a typo'd "reslt" beside a
                // result) streamed audio or read as an RPC error as
                // if it answered this request. Unknown members
                // inside the result object stay tolerated.
                else -> throw EnvelopeProtocolException("Server reply has an unknown member")
            }
        }
        requireNoTrailingData()
        if (!hasValidId) throw EnvelopeProtocolException("Server reply has no id")
        val finalRpcError = rpcError
        if (finalRpcError != null) return finalRpcError
        return resultResponse ?: throw EnvelopeProtocolException("Server reply has neither result nor error")
    }

// A frame complete on its first data: line wins on its
    // own, mirroring the buffered parser's
    // individual-payload-first order: only junk after it
    // on that same line fails it, and following data:
    // lines are never pulled in. A frame that joined
    // following data: lines must instead account for the
    // whole run: junk on a later line of the run fails
    // it, a blank line or [DONE] ends it clean.
    private fun requireNoTrailingData() {
        val dataSource = source as? SseDataCharSource
        if (dataSource == null || dataSource.crossedBoundary) {
            skipWhitespaceChars(source)
            if (source.peek() != -1) throw EnvelopeProtocolException("Unexpected data after JSON value")
            return
        }
        while (dataSource.peekSameLine() == ' '.code || dataSource.peekSameLine() == '\t'.code) {
            dataSource.read()
        }
        if (dataSource.peekSameLine() != -1) {
            throw EnvelopeProtocolException("Unexpected data after JSON value")
        }
    }

    private fun claimEnvelopeMember(
        seen: Boolean,
        name: String,
    ): Boolean {
        if (seen) throw EnvelopeProtocolException("Server reply repeats the $name member")
        return true
    }

    // Only a string or number can be the id this client sent
    // (JSON-RPC 2.0 section 5), mirroring parseResponse (slice
    // 740): a boolean, object, or array id previously counted as
    // valid here, so such a frame streamed audio (or read as an
    // RPC error) as if it answered this request. Null keeps the
    // existing no-id outcome. A numeric id must also be a whole
    // number in Int range, mirroring parseResponse (slice 764):
    // this client only sends Int ids, so a fractional,
    // exponent-form, non-finite, or out-of-range numeric id
    // cannot be an echo of one, yet any number was skipped
    // unread here and counted valid. A string id is likewise
    // bounded at the 128-char cap parseResponse applies
    // (slice 763): any string was skipped unread here, so an
    // overlong id counted valid too. readSmallString caps its
    // kept text well past 128, so its length still judges the
    // cap. Shape alone still let a reply answering some
    // other request stream its audio as this request's: when
    // the caller names the id it sent, only that exact Int
    // counts (a string id cannot be its echo), mirroring the
    // buffered parseResponseBody correlation. An SSE frame
    // with a foreign id is skipped for the next frame; a
    // foreign id after the result still ends the envelope
    // unreadable, the ordering caveat the other guards have.
    private fun readEnvelopeId(): Boolean {
        val first = source.peek()
        return when {
            first == 'n'.code -> {
                skipLiteral("null")
                false
            }
            first == '"'.code -> {
                if (readSmallString().text.length > MAX_STREAM_ID_CHARS) {
                    throw EnvelopeProtocolException("Server reply id is too long")
                }
                if (expectedId != null) {
                    throw EnvelopeProtocolException("Server reply id does not match the request")
                }
                true
            }
            first == '-'.code || first in '0'.code..'9'.code -> {
                val id = readNumberRaw().toIntOrNull()
                if (id == null) {
                    throw EnvelopeProtocolException("Server reply id is not a whole number")
                }
                if (expectedId != null && id != expectedId) {
                    throw EnvelopeProtocolException("Server reply id does not match the request")
                }
                true
            }
            else -> throw EnvelopeProtocolException("Server reply id is not a string or number")
        }
    }

    private fun parseErrorObject(): SpeakStreamResponse.RpcError {
        if (!consume('{')) throw EnvelopeProtocolException("Server error is not an object")
        var code: Int? = null
        var message: String? = null
        // A repeated member inside the error object is not an
        // error, mirroring parseResponse's duplicate-member
        // rejection: this parser judged each occurrence on its
        // own and kept the last, so a fractional code or a
        // non-string message followed by a valid one read as a
        // clean RPC error, and two codes silently picked the
        // second. The guard fires before the repeated member's
        // value is read. Only code/message/data belong in an
        // error object (JSON-RPC 2.0 section 5.1), as in
        // parseResponse: an unknown member was skipped unread
        // and the frame read as a clean RPC error. The data
        // member stays tolerated once.
        val seenMembers = mutableSetOf<String>()
        forEachObjectEntry { key, identity ->
            if (!seenMembers.add(identity)) {
                throw EnvelopeProtocolException("Server error repeats the $key member")
            }
            when (key) {
                "code" -> code = readNumberRaw().toIntOrNull()
                "message" -> message = readOptionalString(2)
                "data" -> skipValue(2)
                else -> throw EnvelopeProtocolException("Server error has an unknown member")
            }
        }
        val finalCode = code ?: throw EnvelopeProtocolException("Server error has no code")
        val finalMessage = message ?: throw EnvelopeProtocolException("Server error has no message")
        return SpeakStreamResponse.RpcError(finalCode, finalMessage)
    }

    private fun parseResultObject(): SpeakStreamResponse {
        if (!consume('{')) throw EnvelopeProtocolException("Server result is not an object")
        val state = ResultScanState()
        // A repeated member inside the result object is not a
        // result, mirroring parseResponse's duplicate-member
        // rejection (and the error-object guard above): this
        // parser judged each occurrence on its own, so an
        // isError:true ahead of the content followed by a second
        // isError:false read the error text as speech audio, a
        // non-boolean isError was papered over by a later valid
        // one, and a repeated content streamed its audio again.
        // The guard fires before the repeated member's value is
        // read, so a duplicate ahead of the content streams
        // nothing; one after the content still ends the envelope
        // unreadable, the same ordering caveat the other envelope
        // guards already have. Unknown members stay tolerated
        // once, as in parseResponse.
        val seenMembers = mutableSetOf<String>()
        forEachObjectEntry { key, identity ->
            if (!seenMembers.add(identity)) {
                throw EnvelopeProtocolException("Server result repeats the $key member")
            }
            when (key) {
                // A present isError must be a boolean, as in
                // the buffered parsers: a non-boolean value was
                // skipped and defaulted to false, so a tool
                // error flagged "true", 1, or null read its
                // error text as speech. The guard fires at the
                // member's position; one after the content
                // still ends the envelope unreadable, the same
                // ordering caveat the duplicate guard has.
                "isError" -> {
                    if (source.peek() == 't'.code || source.peek() == 'f'.code) {
                        state.isError = parseBoolean()
                    } else {
                        throw EnvelopeProtocolException("Tool result isError is not a boolean")
                    }
                }
                "content" -> {
                    if (source.peek() == '['.code) {
                        state.hasContent = true
                        parseContentArray(state)
                    } else {
                        skipValue(2)
                    }
                }
                else -> skipValue(2)
            }
        }
        return finalizeResultState(state)
    }

    private fun finalizeResultState(state: ResultScanState): SpeakStreamResponse {
        if (!state.hasContent) return SpeakStreamResponse.ProtocolError("Tool result has no content")
        if (!state.foundTextBlock) return SpeakStreamResponse.ProtocolError("Tool result has no text block")
        if (!state.foundTextField) return SpeakStreamResponse.ProtocolError("Tool result text block has no text")
        if (state.isError) return SpeakStreamResponse.ToolError(state.errorText)
        // Audio from a block that never confirmed type:"text"
        // is already in the output ahead of the real block's,
        // so the reply cannot read as Audio; a protocol error
        // makes the caller discard the whole output. An
        // isError reply above is unaffected: its text was
        // drained as error text, never streamed as audio
        // ahead of a success.
        if (state.unconfirmedTextStreamed) {
            return SpeakStreamResponse.ProtocolError("Tool result content block is not a text block")
        }
        val innerError = state.innerError
        if (innerError != null) return SpeakStreamResponse.ProtocolError(innerError.message ?: "Bad tool result from server")
        return SpeakStreamResponse.Audio(state.mimeType, state.durationSeconds)
    }

    private fun parseContentArray(state: ResultScanState) {
        consume('[')
        skipWhitespaceChars(source)
        if (consume(']')) return
        while (true) {
            skipWhitespaceChars(source)
            if (!state.foundTextBlock && source.peek() == '{'.code) {
                parseContentBlock(state)
            } else {
                skipValue(3)
            }
            skipWhitespaceChars(source)
            if (consume(']')) return
            if (!consume(',')) throw EnvelopeProtocolException("Expected ',' or ']' in JSON array")
        }
    }

    private fun parseContentBlock(state: ResultScanState) {
        consume('{')
        var blockType: String? = null
        var sawTextInBlock = false
        var textReadUnconfirmed = false
        // A repeated member inside a content block is not a
        // block, mirroring parseResponse's duplicate-member
        // rejection (and the result/error-object guards above):
        // this parser judged each occurrence on its own, so a
        // non-text or non-string type followed by a second
        // type:"text" reclassified the block and streamed its
        // text as speech, and a repeated text streamed its
        // audio again. The guard fires before the repeated
        // member's value is read, so a duplicate ahead of the
        // text streams nothing; one after the text still ends
        // the envelope unreadable, the same ordering caveat the
        // other envelope guards already have. Unknown members
        // stay tolerated once, as in parseResponse.
        val seenMembers = mutableSetOf<String>()
        forEachObjectEntry { key, identity ->
            if (!seenMembers.add(identity)) {
                throw EnvelopeProtocolException("Server content block repeats the $key member")
            }
            when {
                key == "type" && source.peek() == '"'.code -> blockType = readSmallString().text
                key == "text" && source.peek() == '"'.code && (blockType == null || blockType == "text") -> {
                    sawTextInBlock = true
                    // Text ahead of the type member streams
                    // before the block is known to be a text
                    // block; remember that, so a block that
                    // never confirms type:"text" (image,
                    // missing, or non-string type) cannot
                    // prepend its audio to the real block's
                    // and still read as Audio. Text before a
                    // confirming type:"text" is unaffected.
                    if (blockType == null) textReadUnconfirmed = true
                    readSpeakTextValue(state)
                }
                else -> skipValue(4)
            }
        }
        if (blockType == "text") {
            state.foundTextBlock = true
            state.foundTextField = sawTextInBlock
        } else if (textReadUnconfirmed) {
            state.unconfirmedTextStreamed = true
        }
    }

    private fun readSpeakTextValue(state: ResultScanState) {
        consume('"')
        val unescape = JsonStringUnescapeCharSource(source, isInner = false)
        val capturing = PrefixCapturingCharSource(unescape, MAX_ERROR_TEXT_CHARS)
        if (state.isError) {
            drainCharSource(capturing)
            state.errorText = capturing.capturedText()
            return
        }
        try {
            val innerParser = SpeakEnvelopeParser(capturing, audioOut, isInner = true)
            val audio = innerParser.parseInnerSpeakJson()
            state.mimeType = audio.mimeType
            state.durationSeconds = audio.durationSeconds
            drainCharSource(capturing)
        } catch (e: ToolResultProtocolException) {
            state.innerError = e
            drainCharSource(capturing)
        }
        state.errorText = capturing.capturedText()
    }

    fun parseInnerSpeakJson(): SpeakStreamResponse.Audio {
        skipWhitespaceChars(source)
        // One leading BOM is framing, as at the reply level:
        // ahead of the inner speech JSON it read as not JSON
        // here and hid the object in the buffered parsers.
        if (source.peek() == '\uFEFF'.code) {
            source.read()
            skipWhitespaceChars(source)
        }
        if (!consume('{')) throw ToolResultProtocolException("Speech result is not JSON")
        var hasAudio = false
        var mimeType: String? = null
        var durationSeconds: Double? = null
        // A repeated member inside the speech result is not a
        // result, mirroring the duplicate-member rejection in
        // parseResponse and the envelope guards above: this
        // parser judged each occurrence on its own, so a second
        // audio_base64 decoded and appended its audio again, a
        // non-string audio_base64 was papered over by a later
        // valid one, and a repeated mime_type/duration_seconds
        // silently kept the last value. The guard fires before
        // the repeated member's value is read, so the repeated
        // audio never streams; a duplicate after the audio
        // still ends the result as a protocol error, the same
        // ordering caveat the envelope guards already have.
        // Unknown members stay tolerated once.
        val seenMembers = mutableSetOf<String>()
        forEachObjectEntry { key, identity ->
            if (!seenMembers.add(identity)) {
                throw ToolResultProtocolException("Speech result repeats the $key member")
            }
            when (key) {
                "audio_base64" -> {
                    if (source.peek() == '"'.code) {
                        hasAudio = decodeAudioBase64String()
                    } else {
                        skipValue(1)
                    }
                }
                "mime_type" -> mimeType = readOptionalMimeType()
                "duration_seconds" -> durationSeconds = readOptionalNumber()
                else -> skipValue(1)
            }
        }
        skipWhitespaceChars(source)
        if (source.peek() != -1) throw ToolResultProtocolException("Speech result is not JSON")
        if (!hasAudio) throw ToolResultProtocolException("Speech result has no audio")
        return SpeakStreamResponse.Audio(mimeType, durationSeconds)
    }

    private inline fun forEachObjectEntry(onEntry: (String, String) -> Unit) {
        skipWhitespaceChars(source)
        if (consume('}')) return
        while (true) {
            skipWhitespaceChars(source)
            val key = readSmallString()
            skipWhitespaceChars(source)
            if (!consume(':')) throwParseError("Expected ':' in JSON object")
            skipWhitespaceChars(source)
            onEntry(key.text, key.identity)
            skipWhitespaceChars(source)
            if (consume('}')) return
            if (!consume(',')) throwParseError("Expected ',' or '}' in JSON object")
        }
    }

    private fun readOptionalString(depth: Int): String? {
        if (source.peek() != '"'.code) {
            skipValue(depth)
            return null
        }
        return readSmallString().text
    }

    // A mime type past the small-string cap is not the type
    // the server sent: the truncated prefix read as a real
    // type here, where a non-string already reads as absent.
    // A blank type is no type at all either, mirroring the
    // plain parser and blank language (slice 761). Drop both
    // like an unshowable duration; audio unaffected.
    private fun readOptionalMimeType(): String? {
        if (source.peek() != '"'.code) {
            skipValue(1)
            return null
        }
        val mime = readSmallString()
        return if (mime.truncated || mime.text.isBlank()) null else mime.text
    }

    // True when any audio actually decoded: an empty string
    // is present but carries no speech, so it leaves hasAudio
    // false and the result fails as no audio, like a missing
    // member (the buffered parser throws the same way).
    private fun decodeAudioBase64String(): Boolean {
        consume('"')
        val b64Source = JsonStringUnescapeCharSource(source, isInner = true)
        val decoder = StreamingBase64Decoder(audioOut)
        while (true) {
            val ch = b64Source.read()
            if (ch == -1) break
            decoder.feed(ch)
        }
        decoder.finish()
        return decoder.decodedBytes > 0
    }

    private fun readOptionalNumber(): Double? {
        val ch = source.peek()
        if (ch != '-'.code && ch !in '0'.code..'9'.code) {
            skipValue(1)
            return null
        }
        return parseDurationSeconds(readNumberRaw())
    }

    // The kept text is capped, but a member name's identity
    // is not: duplicate checks judged the truncated prefix,
    // so distinct long unknown names sharing their first
    // MAX_SMALL_STRING_CHARS read as a repeat and a valid
    // reply was rejected. Identity carries the full length
    // and two hashes of every char, so only a real repeat
    // collides; known names are short and match on text.
    private fun readSmallString(): SmallString {
        if (!consume('"')) throwParseError("Expected a string in JSON")
        val unescape = JsonStringUnescapeCharSource(source, isInner = isInner)
        val accumulator = SmallStringAccumulator()
        while (true) {
            val ch = unescape.read()
            if (ch == -1) break
            accumulator.append(ch.toChar())
        }
        return accumulator.finish()
    }

    // Strict JSON number grammar (RFC 8259 section 6),
    // mirroring parseResponse's parseNumber: this reader
    // accepted any run of digits and ".eE+-", so a leading
    // zero ("01" read as error code 1), a bare fraction or
    // exponent ("1.", "1e", "1e+"), or a stray sign inside
    // the token ("1-2", "--1") passed as a number in an id,
    // an error code, a duration, or a skipped value, and an
    // unbounded digit run was buffered whole. The token is
    // capped while it is read, so an oversized number is
    // rejected without materializing it.
    private fun readNumberRaw(): String {
        val sb = StringBuilder()
        if (source.peek() == '-'.code) appendNumberChar(sb)
        readNumberIntPart(sb)
        if (source.peek() == '.'.code) {
            appendNumberChar(sb)
            appendRequiredDigits(sb)
        }
        val ch = source.peek()
        if (ch == 'e'.code || ch == 'E'.code) {
            appendNumberChar(sb)
            val sign = source.peek()
            if (sign == '+'.code || sign == '-'.code) appendNumberChar(sb)
            appendRequiredDigits(sb)
        }
        return sb.toString()
    }

    private fun readNumberIntPart(sb: StringBuilder) {
        when (source.peek()) {
            '0'.code -> {
                appendNumberChar(sb)
                if (source.peek() in '0'.code..'9'.code) {
                    throwParseError("Bad number in JSON")
                }
            }
            in '1'.code..'9'.code -> appendDigits(sb)
            else -> throwParseError("Bad number in JSON")
        }
    }

    private fun appendRequiredDigits(sb: StringBuilder) {
        if (appendDigits(sb) == 0) throwParseError("Bad number in JSON")
    }

    private fun appendDigits(sb: StringBuilder): Int {
        var count = 0
        while (source.peek() in '0'.code..'9'.code) {
            appendNumberChar(sb)
            count++
        }
        return count
    }

    private fun appendNumberChar(sb: StringBuilder) {
        sb.append(source.read().toChar())
        if (sb.length > MAX_STREAM_NUMBER_LENGTH) {
            throwParseError("Number in JSON is too long")
        }
    }

    private fun parseBoolean(): Boolean =
        if (source.peek() == 't'.code) {
            skipLiteral("true")
            true
        } else {
            skipLiteral("false")
            false
        }

    private fun skipValue(depth: Int) {
        if (depth > MAX_STREAM_JSON_DEPTH) throwParseError("JSON is nested too deep")
        val ch = source.peek()
        if (ch == -1) throwParseError("Unexpected end of JSON")
        when (ch.toChar()) {
            '{' -> skipObject(depth)
            '[' -> skipArray(depth)
            '"' -> skipString()
            't' -> skipLiteral("true")
            'f' -> skipLiteral("false")
            'n' -> skipLiteral("null")
            else -> {
                if (ch == '-'.code || ch in '0'.code..'9'.code) {
                    readNumberRaw()
                } else {
                    throwParseError("Unexpected character in JSON")
                }
            }
        }
    }

    private fun skipObject(depth: Int) {
        consume('{')
        skipWhitespaceChars(source)
        if (consume('}')) return
        // A repeated member inside a skipped object is not
        // well-formed either, mirroring parseResponse's
        // duplicate-member rejection at any nesting (and the
        // envelope guards above): skipped values discarded
        // their keys unread, so a duplicate inside an unknown
        // member, an error's data, an extra content block, or
        // a non-string field's object value passed silently
        // while the same frame through parseResponse was
        // rejected. Sibling objects may still reuse a name.
        // The guard fires before the repeated member's value
        // is read; throwParseError keeps the outer/inner
        // unreadable-vs-protocol-error split.
        val seenMembers = mutableSetOf<String>()
        while (true) {
            skipWhitespaceChars(source)
            val key = readSmallString()
            if (!seenMembers.add(key.identity)) {
                throwParseError("Duplicate member in JSON object")
            }
            skipWhitespaceChars(source)
            if (!consume(':')) throwParseError("Expected ':' in JSON object")
            skipWhitespaceChars(source)
            skipValue(depth + 1)
            skipWhitespaceChars(source)
            if (consume('}')) return
            if (!consume(',')) throwParseError("Expected ',' or '}' in JSON object")
        }
    }

    private fun skipArray(depth: Int) {
        consume('[')
        skipWhitespaceChars(source)
        if (consume(']')) return
        while (true) {
            skipWhitespaceChars(source)
            skipValue(depth + 1)
            skipWhitespaceChars(source)
            if (consume(']')) return
            if (!consume(',')) throwParseError("Expected ',' or ']' in JSON array")
        }
    }

    private fun skipString() {
        if (!consume('"')) throwParseError("Expected a key in JSON object")
        drainCharSource(JsonStringUnescapeCharSource(source, isInner = isInner))
    }

    private fun skipLiteral(expected: String) {
        for (c in expected) {
            if (source.read() != c.code) throwParseError("Bad literal in JSON")
        }
    }

    private fun consume(expected: Char): Boolean {
        if (source.peek() == expected.code) {
            source.read()
            return true
        }
        return false
    }

    private fun throwParseError(message: String): Nothing {
        if (isInner) throw ToolResultProtocolException(message)
        throw EnvelopeProtocolException(message)
    }
}

private class SmallString(
    val text: String,
    val identity: String,
    val truncated: Boolean,
)

private class SmallStringAccumulator {
    private val sb = StringBuilder()
    private var length = 0
    private var fnvHash = FNV_OFFSET_BASIS
    private var polyHash = POLY_HASH_SEED

    fun append(ch: Char) {
        length++
        fnvHash = (fnvHash xor ch.code.toLong()) * FNV_PRIME
        polyHash = polyHash * POLY_HASH_MULTIPLIER + ch.code
        if (sb.length < MAX_SMALL_STRING_CHARS) sb.append(ch)
    }

    fun finish(): SmallString {
        val kept = sb.toString()
        val truncated = length > MAX_SMALL_STRING_CHARS
        val identity = if (truncated) "$kept\u0000$length:$fnvHash:$polyHash" else kept
        // Truncation never leaves a lone high surrogate
        // behind, mirroring boundedErrorDisplay: a pair
        // straddling the cap kept its high half in the RPC
        // error message, which displays as replacement text.
        // Identity above still judges the whole name.
        val text =
            if (truncated && kept.lastOrNull()?.isHighSurrogate() == true) kept.dropLast(1) else kept
        return SmallString(text, identity, truncated)
    }
}

private const val STREAM_BYTE_BUFFER_SIZE = 16 * 1024
private const val STREAM_CHAR_BUFFER_SIZE = 8 * 1024
private const val MAX_STREAM_JSON_DEPTH = 64
private const val MAX_STREAM_NUMBER_LENGTH = 64
private const val MAX_STREAM_ID_CHARS = 128
private const val MAX_ERROR_TEXT_CHARS = 4096
private const val MAX_SMALL_STRING_CHARS = 1024
private const val FNV_OFFSET_BASIS = -3750763034362895579L
private const val FNV_PRIME = 1099511628211L
private const val POLY_HASH_SEED = 7L
private const val POLY_HASH_MULTIPLIER = 31L
private const val CONTROL_CHAR_LIMIT = 0x20
private const val HEX_DIGITS = 4
private const val NO_CHAR = -2
private const val BASE64_QUANTUM = 4
private const val BASE64_TABLE_SIZE = 128
private const val SSE_DATA_PREFIX = "data:"
private const val SSE_DONE_TERMINATOR = "[DONE]"
private const val INVALID_BASE64_MESSAGE = "Speech result audio is not valid base64"

private val BASE64_DECODE_TABLE: IntArray =
    IntArray(BASE64_TABLE_SIZE) { -1 }.apply {
        for (c in 'A'..'Z') this[c.code] = c.code - 'A'.code
        for (c in 'a'..'z') this[c.code] = c.code - 'a'.code + 26
        for (c in '0'..'9') this[c.code] = c.code - '0'.code + 52
        this['+'.code] = 62
        this['/'.code] = 63
    }
