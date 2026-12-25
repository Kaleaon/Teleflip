package com.teleflip.app.mcp.control

import java.io.ByteArrayOutputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.CodingErrorAction
import java.security.MessageDigest
import java.util.Base64
import javax.net.ssl.SNIHostName
import javax.net.ssl.SSLParameters

/**
 * Reassembles fragmented WebSocket data messages for the MCP
 * relay client (RFC 6455 section 5.4). The relay may split a
 * text message into a FIN=0 text frame plus continuation
 * frames; without reassembly the first fragment was handed to
 * the JSON parser as if complete and every continuation was
 * dropped, so the command silently never ran.
 *
 * Control frames (ping/pong/close) may legally interleave
 * between fragments and leave the pending message untouched.
 * Fragmented binary messages are buffered and discarded: the
 * relay protocol is text-only, but a binary message must not
 * corrupt the fragment state of a later text message. The
 * aggregate size is capped at [maxBytes] and its total age at
 * [maxPendingMs]: each frame is already deadline-bounded, but
 * fragments (or interleaved pings) arriving just inside the
 * dead-relay window would otherwise keep one unfinished
 * message -- and with it the whole session, since no new data
 * frame may start -- alive indefinitely. A protocol violation
 * (continuation with nothing pending, a new data frame while
 * one is pending, an over-cap message, or a pending message
 * past its age budget) throws [IllegalStateException], which
 * the relay loop already treats as a lost connection and
 * reconnects from.
 */
internal class McpFrameReassembler(
    private val maxBytes: Int,
    private val maxPendingMs: Long = DEFAULT_MAX_PENDING_MS,
) {
    private var pendingOpcode: Int = NO_PENDING
    private var pending: ByteArrayOutputStream? = null
    private var pendingDeadline: McpReadDeadline? = null

    /**
     * Feed one frame. Returns the complete text payload when a
     * text message finishes (fragmented or not), otherwise null.
     */
    fun accept(
        fin: Boolean,
        opcode: Int,
        payload: ByteArray,
        nowMs: Long = System.currentTimeMillis(),
    ): ByteArray? =
        when (opcode) {
            OP_CONTINUATION -> acceptContinuation(fin, payload, nowMs)
            OP_TEXT, OP_BINARY -> acceptData(fin, opcode, payload, nowMs)
            OP_CLOSE, OP_PING, OP_PONG -> {
                checkPendingAge(nowMs)
                null
            }
            else -> error("unknown opcode: $opcode")
        }

    /**
     * Throw if a fragmented message has been pending past its
     * age budget at [nowMs]. The relay loop calls this on its
     * idle tick and for frames it handles itself (ping/close),
     * so the bound holds even when no continuation ever arrives.
     */
    fun checkPendingAge(nowMs: Long) {
        pendingDeadline?.check(nowMs)
    }

    private fun acceptData(
        fin: Boolean,
        opcode: Int,
        payload: ByteArray,
        nowMs: Long,
    ): ByteArray? {
        check(pending == null) { "data frame while fragmented message pending" }
        if (payload.size > maxBytes) error("frame too large")
        if (fin) return payload.takeIf { opcode == OP_TEXT }
        pendingOpcode = opcode
        pending = ByteArrayOutputStream().apply { write(payload) }
        pendingDeadline = McpReadDeadline(nowMs, maxPendingMs, "fragmented relay message")
        return null
    }

    private fun acceptContinuation(
        fin: Boolean,
        payload: ByteArray,
        nowMs: Long,
    ): ByteArray? {
        val buffer = pending ?: error("continuation frame with no pending message")
        checkPendingAge(nowMs)
        if (buffer.size() + payload.size > maxBytes) error("frame too large")
        buffer.write(payload)
        if (!fin) return null
        val complete = buffer.toByteArray()
        val wasText = pendingOpcode == OP_TEXT
        pending = null
        pendingOpcode = NO_PENDING
        pendingDeadline = null
        return complete.takeIf { wasText }
    }

    private companion object {
        const val DEFAULT_MAX_PENDING_MS = 90_000L
        const val NO_PENDING = -1
        const val OP_CONTINUATION = 0
        const val OP_TEXT = 1
        const val OP_BINARY = 2
        const val OP_CLOSE = 8
        const val OP_PING = 9
        const val OP_PONG = 10
    }
}

/**
 * Validate one server-to-client frame header (RFC 6455 sections
 * 5.1, 5.2 and 5.5). No extensions were negotiated, so the RSV
 * bits must be clear; a server must never mask its frames;
 * control frames (close/ping/pong) must not be fragmented and
 * carry at most 125 payload bytes; reserved opcodes are a
 * protocol error; and the payload length must use the minimal
 * encoding (a length under 126 in the 126/127 extended forms,
 * or under 65536 in the 127 form, is a protocol error -- the
 * 64-bit form's top bit is already rejected as a negative
 * length). Before this check a fragmented or oversized
 * ping was answered with an equally invalid oversized pong,
 * masked server frames were silently unmasked, unknown
 * opcodes were ignored, and non-minimal lengths were accepted
 * -- each leaves the stream in a state the relay can
 * legitimately drop, with no local trace of why.
 * Throws [IllegalStateException], which the relay loop already
 * treats as a lost connection and reconnects from.
 */
internal fun validateMcpServerFrame(
    firstByte: Int,
    masked: Boolean,
    payloadLength: Long,
    lengthForm: Int,
) {
    check(firstByte and 0x70 == 0) { "reserved bits set" }
    check(!masked) { "masked server frame" }
    check(payloadLength >= 0) { "negative frame length" }
    when (lengthForm) {
        in 0..125 -> check(payloadLength == lengthForm.toLong()) { "length form mismatch" }
        126 -> check(payloadLength in 126..0xFFFF) { "non-minimal frame length" }
        127 -> check(payloadLength > 0xFFFF) { "non-minimal frame length" }
        else -> error("unknown length form: $lengthForm")
    }
    when (val opcode = firstByte and 0x0F) {
        0, 1, 2 -> Unit
        8, 9, 10 -> {
            check(firstByte and 0x80 != 0) { "fragmented control frame" }
            check(payloadLength <= 125) { "oversized control frame" }
        }
        else -> error("unknown opcode: $opcode")
    }
}

/**
 * Validate a relay close frame's payload (RFC 6455 sections
 * 5.5.1 and 7.4). The payload is either empty or a two-byte
 * status code plus an optional UTF-8 reason; a one-byte
 * payload, a reserved code (1004/1005/1006/1015, anything
 * below 1000, 1016-2999, or 5000+), or a non-UTF-8 reason is
 * a protocol error. Before this check the close payload was
 * dropped unread, so there was nothing safe to echo back --
 * echoing a reserved code such as 1005 would itself violate
 * the protocol. Throws [IllegalStateException], which the
 * relay loop already treats as a lost connection.
 */
internal fun validateMcpClosePayload(payload: ByteArray) {
    check(payload.size != 1) { "one-byte close payload" }
    if (payload.isEmpty()) return
    val code = ((payload[0].toInt() and 0xFF) shl 8) or (payload[1].toInt() and 0xFF)
    val defined = code in 1000..1014 && code != 1004 && code != 1005 && code != 1006
    check(defined || code in 3000..4999) { "reserved close code: $code" }
    if (payload.size == 2) return
    decodeStrictUtf8(ByteBuffer.wrap(payload, 2, payload.size - 2), "close reason is not valid UTF-8")
}

/**
 * Decode one complete relay text message (RFC 6455 sections
 * 5.6 and 8.1). The payload must be valid UTF-8; an endpoint
 * that receives invalid UTF-8 in a text message must fail the
 * connection. Before this check the assembled bytes went
 * through String(bytes, UTF_8), which silently substitutes
 * U+FFFD for malformed sequences -- a corrupted command could
 * parse as different JSON (or fail parsing with no trace of
 * the real cause) instead of failing the session into the
 * relay loop's reconnect. Validation runs on the assembled
 * message, never per fragment: a multi-byte codepoint may
 * legally straddle a fragment boundary. Throws
 * [IllegalStateException], which the relay loop already treats
 * as a lost connection and reconnects from.
 */
internal fun decodeMcpTextMessage(payload: ByteArray): String = decodeStrictUtf8(ByteBuffer.wrap(payload), "text message is not valid UTF-8")

private fun decodeStrictUtf8(
    buffer: ByteBuffer,
    errorMessage: String,
): String {
    val decoder =
        Charsets.UTF_8
            .newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
    try {
        return decoder.decode(buffer).toString()
    } catch (e: CharacterCodingException) {
        throw IllegalStateException(errorMessage, e)
    }
}

/** Sec-WebSocket-Accept value for [key] (RFC 6455 section 4.2.2). */
internal fun mcpWebSocketAccept(key: String): String {
    val digest = MessageDigest.getInstance("SHA-1")
    val hashed = digest.digest((key + "258EAFA5-E914-47DA-95CA-C5AB0DC85B11").toByteArray(Charsets.UTF_8))
    return Base64.getEncoder().encodeToString(hashed)
}

/**
 * Validate the relay's opening handshake response (RFC 6455
 * section 4.2.2). Before this check any response head containing
 * " 101" anywhere -- an error page, a proxy notice, a header
 * value -- was treated as a successful upgrade, so the app sent
 * its app_ready frame into a plain HTTP stream and then parsed
 * whatever came back as WebSocket frames. The status line must
 * be exactly HTTP/1.1 101, Upgrade/Connection must carry the
 * websocket/Upgrade tokens, Sec-WebSocket-Accept must match the
 * key this session sent (proving the peer actually performed
 * the WebSocket handshake), and the server must not select an
 * extension or subprotocol that was never offered. Throws
 * [IllegalStateException], which the relay loop already treats
 * as a lost connection and reconnects from.
 */
internal fun validateMcpHandshake(
    head: String,
    key: String,
) {
    val lines = head.split("\r\n")
    val status = lines.firstOrNull().orEmpty().split(" ")
    check(status.size >= 2 && status[0] == "HTTP/1.1" && status[1] == "101") {
        "relay refused upgrade: ${lines.firstOrNull()}"
    }
    val headers = mutableMapOf<String, MutableList<String>>()
    for (line in lines.drop(1)) {
        val colon = line.indexOf(':')
        if (colon <= 0) continue
        val name = line.substring(0, colon).trim().lowercase()
        headers.getOrPut(name) { mutableListOf() }.add(line.substring(colon + 1).trim())
    }

    fun hasToken(
        name: String,
        token: String,
    ): Boolean =
        headers[name].orEmpty().any { value ->
            value.split(',').any { it.trim().equals(token, ignoreCase = true) }
        }
    check(hasToken("upgrade", "websocket")) { "relay handshake missing Upgrade: websocket" }
    check(hasToken("connection", "upgrade")) { "relay handshake missing Connection: Upgrade" }
    check(headers["sec-websocket-accept"].orEmpty().any { it == mcpWebSocketAccept(key) }) {
        "relay handshake Sec-WebSocket-Accept mismatch"
    }
    check("sec-websocket-extensions" !in headers) { "relay selected an unoffered extension" }
    check("sec-websocket-protocol" !in headers) { "relay selected an unoffered subprotocol" }
}

/**
 * TLS parameters for the relay socket. A raw SSLSocket verifies
 * the certificate chain but NOT the hostname (that check is
 * HttpsURLConnection's, or the app's when it sets endpoint
 * identification), so without this any host holding any valid
 * certificate could impersonate the relay -- and the first
 * thing the app sends it is the room's bearer token, after
 * which the impostor can issue navigation commands. HTTPS
 * endpoint identification makes the handshake fail unless the
 * certificate is valid for [host]; the explicit SNI name keeps
 * virtual-hosted relays routing to the right certificate.
 */
internal fun mcpRelaySslParameters(host: String): SSLParameters =
    SSLParameters().apply {
        endpointIdentificationAlgorithm = "HTTPS"
        serverNames = listOf(SNIHostName(host))
    }

/**
 * Absolute deadline for one relay read phase (the opening
 * handshake, or one frame after its first byte). The socket
 * timeout alone is per-read: it resets on every byte, so a
 * relay trickling one byte just inside each timeout could hold
 * the handshake open for days (90 s per byte over an 8 KB head)
 * or stretch one frame past every silence check, because the
 * dead-relay test only runs when a read actually times out.
 * The caller shrinks the socket timeout to [remainingMs] before
 * each read and [check]s after it, so the whole phase is bounded
 * by [budgetMs] no matter how the bytes are spaced. Throws
 * [IllegalStateException], which the relay loop already treats
 * as a lost connection and reconnects from.
 */
internal class McpReadDeadline(
    startedAtMs: Long,
    private val budgetMs: Long,
    private val what: String,
) {
    private val expiresAtMs: Long = startedAtMs + budgetMs

    /** Milliseconds left; throws once the budget is spent. */
    fun remainingMs(nowMs: Long): Long {
        val remaining = expiresAtMs - nowMs
        check(remaining > 0) { "$what exceeded ${budgetMs}ms" }
        return remaining
    }

    /** Throw if the budget is spent at [nowMs]. */
    fun check(nowMs: Long) {
        remainingMs(nowMs)
    }
}

/**
 * The JSON-RPC id to echo back, or null when [id] is not a
 * legal request id. JSON-RPC 2.0 ids are a string, a number,
 * or null; before this check any id was echoed verbatim, so an
 * object/array/boolean id (invalid request) still dispatched --
 * including navigation commands -- and a string id could be
 * ~256 KB of the frame echoed straight back. A non-finite
 * number id (1e999 parses to Double infinity) is worse: org.json
 * throws serializing it, outside handleText's dispatch guard,
 * dropping the relay session into reconnect. Legal ids are a
 * string of at most [maxStringLength] chars (real clients send
 * small ints or UUIDs) or a finite number; the caller handles
 * the JSON null sentinel itself.
 */
internal fun mcpEchoableJsonRpcId(
    id: Any?,
    maxStringLength: Int = 128,
): Any? =
    when (id) {
        is String -> id.takeIf { it.length <= maxStringLength }
        is Double -> id.takeIf { it.isFinite() }
        is Float -> id.takeIf { it.isFinite() }
        is Number -> id
        else -> null
    }

/**
 * The JSON-RPC error (code to message) for a malformed
 * request, or null when it may dispatch: the id must be legal
 * ([mcpEchoableJsonRpcId]), the method a string, and params,
 * when present, an object (every method here takes named
 * params). Before the method/params checks org.json's
 * optString coerced a numeric/boolean/object method to text
 * and optJSONObject silently replaced non-object params with
 * an empty object, so a malformed frame still dispatched --
 * status/initialize/tools-list answered as if well-formed --
 * instead of failing as the invalid request it is. A missing
 * method is invalid too; an empty-string method stays a
 * well-formed unknown method for the dispatcher to reject.
 * The "jsonrpc" member, when present, must be exactly the
 * string "2.0": a numeric, boolean, null, or other-version
 * value (a 1.0-era or hand-rolled frame) previously dispatched
 * as if it were a 2.0 request, navigation included. A missing
 * member ([version] null from JSONObject.opt, as opposed to
 * the explicit JSON null sentinel) stays tolerated for the
 * simple clients the connection block invites. A top-level
 * member outside jsonrpc/id/method/params is likewise an
 * invalid request, never silently ignored: a typo'd "param"
 * dropped the real params on the floor while status still
 * answered, and a request carrying result/error members is
 * not a request at all. The offending member is named,
 * echoed bounded ([mcpBoundedEcho]).
 */
internal fun mcpJsonRpcRequestError(
    version: Any?,
    idValid: Boolean,
    method: Any?,
    paramsPresent: Boolean,
    paramsIsObject: Boolean,
    frameKeys: Collection<String> = emptyList(),
): Pair<Int, String>? {
    val unknownMember = frameKeys.firstOrNull { it !in setOf("jsonrpc", "id", "method", "params") }
    return when {
        !idValid -> -32600 to "invalid id"
        version != null && version != "2.0" -> -32600 to "invalid jsonrpc version"
        method !is String -> -32600 to "invalid method"
        paramsPresent && !paramsIsObject -> -32602 to "invalid params"
        unknownMember != null -> -32600 to "unknown member: ${mcpBoundedEcho(unknownMember)}"
        else -> null
    }
}

/** The id to put on an error reply: the legal [id], else the
 * caller's JSON null sentinel for an invalid-id request. */
internal fun mcpJsonRpcReplyId(
    id: Any?,
    nullSentinel: Any,
): Any = id ?: nullSentinel

/**
 * The JSON-RPC error for a text frame that is not a JSON
 * object, answered with id null. Such frames used to be
 * logged as "non-JSON" and silently dropped, so an agent
 * that sent a batch array (MCP removed batching in
 * 2025-03-26), a bare string/number/boolean/null, or
 * malformed JSON waited forever for a reply that could
 * never come and could not tell a rejected frame from a
 * dead relay. A well-formed non-object value is an invalid
 * request (-32600; a batch array names itself), anything
 * else is a parse error (-32700). Classification is lexical
 * on the trimmed frame, matching what the caller's object
 * parse already rejected.
 */
internal fun mcpUnparseableFrameError(text: String): Pair<Int, String> {
    val frame = text.trim()
    val duplicate = mcpDuplicateJsonMember(frame)
    return when {
        duplicate != null -> -32700 to "parse error: duplicate member: ${mcpBoundedEcho(duplicate)}"
        mcpHasTrailingFrameContent(frame) -> -32700 to "parse error: trailing content"
        mcpHasNonStrictJsonSyntax(frame) -> -32700 to "parse error: invalid JSON syntax"
        frame.startsWith("[") && frame.endsWith("]") -> -32600 to "invalid request: batch not supported"
        mcpIsBareJsonValue(frame) -> -32600 to "invalid request: frame must be a JSON object"
        else -> -32700 to "parse error"
    }
}

/** A well-formed JSON string/number/boolean/null value,
 * judged lexically on the trimmed frame. */
private fun mcpIsBareJsonValue(frame: String): Boolean {
    val first = frame.firstOrNull()
    return when {
        frame.length >= 2 && first == '"' && frame.endsWith("\"") -> true
        frame == "true" || frame == "false" || frame == "null" -> true
        first != null && (first.isDigit() || first == '-') && frame.all { it in "0123456789+-.eE" } -> frame.toDoubleOrNull() != null
        else -> false
    }
}

/**
 * True when a JSON object at the start of [text] is followed
 * by non-whitespace content. JSONObject(String) stops at the
 * object's closing brace and ignores the rest, so a frame
 * like `{"id":1,"method":"ping"} garbage` dispatched the
 * ping as if well-formed, and two concatenated frames in one
 * message ran the first while the second vanished with no
 * reply. The scan is string/escape-aware so braces inside
 * strings never close the object early; a frame with no
 * leading object, or one that never closes, is left for the
 * object parse (and mcpUnparseableFrameError) to reject.
 */
internal fun mcpHasTrailingFrameContent(text: String): Boolean {
    val start = text.indexOfFirst { !it.isWhitespace() }
    if (start < 0 || text[start] != '{') return false
    var depth = 0
    var inString = false
    var escaped = false
    for (index in start until text.length) {
        val ch = text[index]
        if (escaped) {
            escaped = false
        } else if (inString) {
            if (ch == '\\') {
                escaped = true
            } else if (ch == '"') {
                inString = false
            }
        } else if (ch == '"') {
            inString = true
        } else if (ch == '{' || ch == '[') {
            depth += 1
        } else if (ch == '}' || ch == ']') {
            depth -= 1
            if (depth == 0) return text.substring(index + 1).any { !it.isWhitespace() }
        }
    }
    return false
}

/**
 * The first duplicated member name in any object in [text],
 * or null when every object's names are unique. org.json
 * keeps the last value for a repeated name, so a frame like
 * `{"id":1,"method":"status","method":"command",...}` ran
 * the second method while the agent believed it sent the
 * first, and a duplicated nested "action" silently replaced
 * the one the agent chose. Names are compared decoded, so
 * an escaped spelling of a name is the same member. Malformed JSON
 * yields null and stays the object parse's rejection; the
 * caller has already bounded nesting depth.
 */
internal fun mcpDuplicateJsonMember(text: String): String? = McpDuplicateMemberScanner(text).scan()

/** Lexical JSON walk reporting a repeated object member. */
private class McpDuplicateMemberScanner(
    private val text: String,
) {
    private var index = 0
    private var duplicate: String? = null

    fun scan(): String? {
        value(0)
        return duplicate
    }

    private fun value(depth: Int) {
        skipWhitespace()
        if (duplicate != null || depth > MAX_DEPTH) return
        when (peek()) {
            '{' -> obj(depth)
            '[' -> array(depth)
            '"' -> string()
            else -> primitive()
        }
    }

    private fun obj(depth: Int) {
        index += 1
        val seen = mutableSetOf<String>()
        skipWhitespace()
        if (peek() == '}') {
            index += 1
            return
        }
        while (duplicate == null) {
            skipWhitespace()
            val name = string() ?: return
            if (!seen.add(name)) {
                duplicate = name
                return
            }
            skipWhitespace()
            if (peek() == ':') index += 1
            value(depth + 1)
            skipWhitespace()
            if (peek() != ',') break
            index += 1
        }
        if (peek() == '}') index += 1
    }

    private fun array(depth: Int) {
        index += 1
        skipWhitespace()
        if (peek() == ']') {
            index += 1
            return
        }
        while (duplicate == null) {
            value(depth + 1)
            skipWhitespace()
            if (peek() != ',') break
            index += 1
        }
        if (peek() == ']') index += 1
    }

    /** The decoded string at the cursor, or null if malformed. */
    private fun string(): String? {
        if (peek() != '"') return null
        index += 1
        val decoded = StringBuilder()
        while (index < text.length) {
            val ch = text[index]
            index += 1
            when (ch) {
                '"' -> return decoded.toString()
                '\\' -> if (!escape(decoded)) return null
                else -> decoded.append(ch)
            }
        }
        return null
    }

    private fun escape(decoded: StringBuilder): Boolean {
        if (index >= text.length) return false
        val esc = text[index]
        index += 1
        if (esc == 'u') return unicodeEscape(decoded)
        val simple = SIMPLE_ESCAPES[esc] ?: return false
        decoded.append(simple)
        return true
    }

    private fun unicodeEscape(decoded: StringBuilder): Boolean {
        if (index + HEX_DIGITS > text.length) return false
        val code = text.substring(index, index + HEX_DIGITS).toIntOrNull(HEX_RADIX) ?: return false
        index += HEX_DIGITS
        decoded.append(code.toChar())
        return true
    }

    private fun primitive() {
        while (index < text.length && text[index] !in ",}]" && !text[index].isWhitespace()) index += 1
    }

    private fun skipWhitespace() {
        while (index < text.length && text[index].isWhitespace()) index += 1
    }

    private fun peek(): Char? = text.getOrNull(index)

    private companion object {
        const val MAX_DEPTH = 64
        const val HEX_DIGITS = 4
        const val HEX_RADIX = 16
        val SIMPLE_ESCAPES =
            mapOf('"' to '"', '\\' to '\\', '/' to '/', 'b' to '\b', 'f' to '\u000C', 'n' to '\n', 'r' to '\r', 't' to '\t')
    }
}

/**
 * True when [text] is not strict JSON. org.json's tokener is
 * lenient where the JSON grammar is not: it accepts
 * single-quoted and unquoted names/values, `=` or `=>`
 * instead of `:`, `;` separators, trailing commas, comments,
 * and numbers like `+1`, `01`, `.5`, `1.` or `0x10`, so a
 * frame no strict JSON-RPC sender could have produced still
 * dispatched -- navigation included -- as if well-formed.
 * An unpaired `\uXXXX` surrogate escape is rejected too:
 * org.json decodes it to a lone surrogate no UTF-8 reply can
 * carry, so it dispatched and echoed as replacement text.
 * A number token longer than 64 chars is rejected as well:
 * a frame may hold ~256 KB of digits, which org.json
 * materializes as a BigInteger/BigDecimal -- as an id it
 * passed the echoable-id check as a Number and echoed the
 * whole token back, defeating the string-id cap, and no
 * number this surface takes (id, limit, progressToken)
 * needs anywhere near 64 chars. The caller runs this walk
 * before the object parse, so the oversized token is never
 * materialized at all.
 * The walk is the strict grammar only (double-quoted strings
 * with JSON escapes, no unescaped control characters, strict
 * numbers and literals, JSON whitespace); the caller has
 * already bounded nesting depth, and duplicate members and
 * trailing content keep their own classifications.
 */
internal fun mcpHasNonStrictJsonSyntax(text: String): Boolean = !McpStrictJsonScanner(text).isStrict()

/** Any frame shape JSONObject would silently misread: trailing
 * content, a duplicated member, or non-strict JSON syntax. */
internal fun mcpFrameShapeRejected(text: String): Boolean {
    return mcpHasTrailingFrameContent(text) || mcpDuplicateJsonMember(text) != null || mcpHasNonStrictJsonSyntax(text)
}

/** Lexical strict-JSON walk; see [mcpHasNonStrictJsonSyntax]. */
private class McpStrictJsonScanner(
    private val text: String,
) {
    private var index = 0

    fun isStrict(): Boolean {
        if (!value(0)) return false
        skipWhitespace()
        return index == text.length
    }

    private fun value(depth: Int): Boolean {
        skipWhitespace()
        if (depth > MAX_DEPTH) return false
        return when (peek()) {
            '{' -> obj(depth)
            '[' -> array(depth)
            '"' -> string()
            't' -> literal("true")
            'f' -> literal("false")
            'n' -> literal("null")
            else -> number()
        }
    }

    private fun obj(depth: Int): Boolean {
        index += 1
        skipWhitespace()
        if (consume('}')) return true
        while (true) {
            skipWhitespace()
            if (!string()) return false
            skipWhitespace()
            if (!consume(':')) return false
            if (!value(depth + 1)) return false
            skipWhitespace()
            if (consume('}')) return true
            if (!consume(',')) return false
        }
    }

    private fun array(depth: Int): Boolean {
        index += 1
        skipWhitespace()
        if (consume(']')) return true
        while (true) {
            if (!value(depth + 1)) return false
            skipWhitespace()
            if (consume(']')) return true
            if (!consume(',')) return false
        }
    }

    private fun string(): Boolean {
        if (!consume('"')) return false
        while (index < text.length) {
            val ch = text[index]
            index += 1
            when {
                ch == '"' -> return true
                ch == '\\' -> if (!escape()) return false
                ch < ' ' -> return false
            }
        }
        return false
    }

    private fun escape(): Boolean {
        if (index >= text.length) return false
        val esc = text[index]
        index += 1
        if (esc != 'u') return esc in "\"\\/bfnrt"
        val unit = unicodeEscape() ?: return false
        return when (unit) {
            in HIGH_SURROGATES -> pairedLowSurrogate()
            in LOW_SURROGATES -> false
            else -> true
        }
    }

    /** The code unit of the `\uXXXX` escape whose hex digits
     * start at [index], advancing past them, or null when the
     * digits are missing or not hex. */
    private fun unicodeEscape(): Int? {
        if (index + HEX_DIGITS > text.length) return null
        val hex = text.substring(index, index + HEX_DIGITS)
        if (!hex.all { it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F' }) return null
        index += HEX_DIGITS
        return hex.toInt(HEX_RADIX)
    }

    /** Consume the `\uXXXX` low surrogate that must directly
     * follow a high surrogate; anything else leaves the high
     * surrogate unpaired. */
    private fun pairedLowSurrogate(): Boolean {
        if (!text.startsWith("\\u", index)) return false
        index += 2
        return unicodeEscape() in LOW_SURROGATES
    }

    private fun number(): Boolean {
        val start = index
        consume('-')
        if (!integerPart()) return false
        if (consume('.') && !digits()) return false
        if (peek() == 'e' || peek() == 'E') {
            index += 1
            if (peek() == '+' || peek() == '-') index += 1
            if (!digits()) return false
        }
        return index - start <= MAX_NUMBER_LENGTH
    }

    private fun integerPart(): Boolean {
        val first = peek() ?: return false
        if (first == '0') {
            index += 1
            return true
        }
        return first in '1'..'9' && digits()
    }

    private fun digits(): Boolean {
        val start = index
        while (index < text.length && text[index] in '0'..'9') index += 1
        return index > start
    }

    private fun literal(word: String): Boolean {
        if (!text.startsWith(word, index)) return false
        index += word.length
        return true
    }

    private fun consume(ch: Char): Boolean {
        if (peek() != ch) return false
        index += 1
        return true
    }

    private fun skipWhitespace() {
        while (index < text.length && text[index] in " \t\n\r") index += 1
    }

    private fun peek(): Char? = text.getOrNull(index)

    private companion object {
        const val MAX_DEPTH = 64
        const val MAX_NUMBER_LENGTH = 64
        const val HEX_DIGITS = 4
        const val HEX_RADIX = 16
        val HIGH_SURROGATES = 0xD800..0xDBFF
        val LOW_SURROGATES = 0xDC00..0xDFFF
    }
}

/**
 * The JSON-RPC error for malformed inner params of the two
 * methods that take a command, or null when they may run:
 * "command" needs a string action, "tools/call" a string tool
 * name, object arguments when present, and a string action
 * inside them for teleflip_command. One level down from
 * [mcpJsonRpcRequestError] the same coercion applied --
 * optString turned a numeric/boolean/object action or tool
 * name into text (failing later as an internal error instead
 * of invalid params) and optJSONObject silently replaced
 * non-object arguments with an empty object, so a malformed
 * teleflip_status call still answered as if well-formed. A
 * missing action/name is invalid too; an empty or unknown
 * string stays the dispatcher's rejection, not this one.
 * [action] is only judged for the command method/tool, so
 * callers may pass whatever was (or was not) there.
 */
internal fun mcpInnerParamsError(
    method: String,
    toolName: Any?,
    argumentsPresent: Boolean,
    argumentsIsObject: Boolean,
    action: Any?,
): Pair<Int, String>? =
    when {
        method == "command" && action !is String -> -32602 to "invalid action"
        method != "tools/call" -> null
        toolName !is String -> -32602 to "invalid tool name"
        argumentsPresent && !argumentsIsObject -> -32602 to "invalid arguments"
        toolName == "teleflip_command" && action !is String -> -32602 to "invalid action"
        else -> null
    }

/** Throw [mcpInnerParamsError] as [IllegalArgumentException]
 * (invalid params, -32602 via [mcpDispatchErrorCode]) when
 * the inner params are malformed; return when they may run.
 * A known tool's argument keys are judged too (see
 * [mcpUnknownKeysError]): an argument the tool does not take
 * is invalid params, never silently ignored. */
internal fun mcpRequireInnerParams(
    method: String,
    toolName: Any?,
    argumentsPresent: Boolean,
    argumentsIsObject: Boolean,
    action: Any?,
    argumentKeys: Collection<String> = emptyList(),
) {
    mcpInnerParamsError(method, toolName, argumentsPresent, argumentsIsObject, action)?.let {
        throw IllegalArgumentException(it.second)
    }
    if (method == "tools/call" && toolName is String) {
        mcpAllowedKeys(toolName)?.let { allowed ->
            mcpUnknownKeysError(argumentKeys, allowed)?.let {
                throw IllegalArgumentException(it.second)
            }
        }
    }
}

/**
 * The JSON-RPC error for malformed "initialize" params, or
 * null when the handshake may answer. The initialize branch
 * never read its params, so a numeric/object
 * protocolVersion or a non-object capabilities/clientInfo
 * still got a success reply -- a hand-rolled or wrong-era
 * client was told the handshake worked and only failed
 * later, opaquely, on its first real call. A present
 * protocolVersion must be a string (any string: version
 * negotiation answers with the server's supported version,
 * per MCP), and capabilities/clientInfo, when present, must
 * be objects (the explicit JSON null sentinel counts as
 * present-and-wrong, since the caller judges by has()).
 * Missing members stay tolerated for the simple clients the
 * connection block invites, matching the missing-"jsonrpc"
 * tolerance in [mcpJsonRpcRequestError]. One level down,
 * clientInfo's name/version (strings in MCP's Implementation
 * shape) get the same present-but-wrong treatment: a numeric
 * or object name/version inside an otherwise-object
 * clientInfo previously passed the handshake untouched.
 */
internal fun mcpInitializeParamsError(
    protocolVersion: Any?,
    capabilitiesPresent: Boolean,
    capabilitiesIsObject: Boolean,
    clientInfoPresent: Boolean,
    clientInfoIsObject: Boolean,
    clientName: Any? = null,
    clientVersion: Any? = null,
): Pair<Int, String>? =
    when {
        protocolVersion != null && protocolVersion !is String -> -32602 to "invalid protocolVersion"
        capabilitiesPresent && !capabilitiesIsObject -> -32602 to "invalid capabilities"
        clientInfoPresent && !clientInfoIsObject -> -32602 to "invalid clientInfo"
        clientName != null && clientName !is String -> -32602 to "invalid clientInfo.name"
        clientVersion != null && clientVersion !is String -> -32602 to "invalid clientInfo.version"
        else -> null
    }

/** Throw [mcpInitializeParamsError] as
 * [IllegalArgumentException] (invalid params, -32602 via
 * [mcpDispatchErrorCode]) when the initialize params are
 * malformed; return when they may answer. */
internal fun mcpRequireInitializeParams(
    protocolVersion: Any?,
    capabilitiesPresent: Boolean,
    capabilitiesIsObject: Boolean,
    clientInfoPresent: Boolean,
    clientInfoIsObject: Boolean,
    clientName: Any? = null,
    clientVersion: Any? = null,
) {
    val error =
        mcpInitializeParamsError(
            protocolVersion,
            capabilitiesPresent,
            capabilitiesIsObject,
            clientInfoPresent,
            clientInfoIsObject,
            clientName,
            clientVersion,
        )
    error?.let {
        throw IllegalArgumentException(it.second)
    }
}

/**
 * The JSON-RPC error for malformed "initialize" capabilities
 * inner members, or null when they may answer. Capabilities
 * itself was judged object-or-not, but its known members
 * (experimental/sampling/elicitation/roots, objects in MCP's
 * ClientCapabilities shape, and roots.listChanged, a boolean)
 * were never read, so a numeric sampling or a string
 * listChanged passed the handshake untouched -- the same
 * present-but-wrong class [mcpInitializeParamsError] closes
 * for clientInfo's name/version. Each member arrives as
 * name to shape: null when missing (tolerated, matching the
 * missing-member tolerance above), true when present as an
 * object, false when present as anything else (the explicit
 * JSON null sentinel included, since the caller judges by
 * has()). Unknown members stay tolerated: capabilities is
 * the extensible member by design.
 */
internal fun mcpCapabilitiesError(
    rootsListChanged: Any?,
    vararg members: Pair<String, Boolean?>,
): Pair<Int, String>? {
    for ((name, isObject) in members) {
        if (isObject == false) return -32602 to "invalid capabilities.$name"
    }
    if (rootsListChanged != null && rootsListChanged !is Boolean) {
        return -32602 to "invalid capabilities.roots.listChanged"
    }
    return null
}

/** One capabilities member's shape for [mcpCapabilitiesError]:
 * null when missing, else whether it arrived as an object. */
internal fun mcpCapabilityMember(
    name: String,
    present: Boolean,
    isObject: Boolean,
): Pair<String, Boolean?> = name to if (present) isObject else null

/** Throw [mcpCapabilitiesError] as [IllegalArgumentException]
 * (invalid params, -32602 via [mcpDispatchErrorCode]) when
 * the capabilities inner members are malformed; return when
 * they may answer. */
internal fun mcpRequireCapabilities(
    rootsListChanged: Any?,
    vararg members: Pair<String, Boolean?>,
) {
    val error = mcpCapabilitiesError(rootsListChanged, *members)
    error?.let {
        throw IllegalArgumentException(it.second)
    }
}

/**
 * The JSON-RPC error for a malformed "tools/list" cursor, or
 * null when the single page may answer. tools/list params were
 * never read, so a present cursor -- numeric, object, the
 * explicit JSON null sentinel, or any string -- silently got
 * the first (only) page again: a client following pagination
 * could loop on the same page forever, and a malformed cursor
 * was told the call was well-formed. This server issues no
 * nextCursor, so every non-empty cursor is one it never
 * issued: invalid params (-32602), per MCP's pagination
 * invalid-cursor example. A missing cursor ([cursor] null
 * from JSONObject.opt) and an empty string stay tolerated,
 * matching the missing-member tolerance above.
 */
internal fun mcpToolsListParamsError(cursor: Any?): Pair<Int, String>? = if (cursor == null || cursor == "") null else -32602 to "invalid cursor"

/** Throw [mcpToolsListParamsError] as
 * [IllegalArgumentException] (invalid params, -32602 via
 * [mcpDispatchErrorCode]) when the cursor is malformed;
 * return when the page may answer. */
internal fun mcpRequireToolsListParams(cursor: Any?) {
    mcpToolsListParamsError(cursor)?.let {
        throw IllegalArgumentException(it.second)
    }
}

/**
 * How many recent events an "events" call may return, judged
 * from the raw "limit" param. The events branch never read its
 * params, so a client asking for the last few entries silently
 * got the whole log (up to the retained maximum) and a
 * malformed limit was told the call was well-formed. A missing
 * limit ([limit] null from JSONObject.opt) keeps the old
 * whole-log answer; a present one must be a positive whole
 * number (org.json may hand back Int, Long, or an integral
 * Double), capped at [maxEvents] so asking for more than is
 * retained is not an error. Anything else -- zero, negative,
 * fractional, string, boolean, object, the explicit JSON null
 * sentinel -- is invalid params (-32602 via
 * [mcpDispatchErrorCode]), never a silent whole log.
 */
internal fun mcpEventsLimit(
    limit: Any?,
    maxEvents: Int,
): Int {
    if (limit == null) return maxEvents
    val value =
        when (limit) {
            is Int -> limit.toLong()
            is Long -> limit
            is Double -> if (limit.isFinite() && limit % 1.0 == 0.0) limit.toLong() else -1L
            else -> -1L
        }
    if (value < 1) throw IllegalArgumentException("invalid limit")
    return value.coerceAtMost(maxEvents.toLong()).toInt()
}

/**
 * True when a frame is a JSON-RPC response (an id with a
 * result or error and no method) rather than a request.
 * This server never sends requests of its own, so a response
 * can only be a relay echo or a peer answering something it
 * invented; answering it with -32600 "invalid method" (the
 * old path, since a response has no method) would itself be
 * a response the peer could answer in turn, ping-ponging
 * error replies over the relay. Responses are ignored
 * outright. A frame with a method is request-shaped even if
 * it also carries result/error members (the request guard
 * then rejects those as unknown members), and a frame with
 * neither method nor result/error stays the invalid request
 * [mcpJsonRpcRequestError] rejects.
 */
internal fun mcpIsResponseFrame(
    hasMethod: Boolean,
    hasResult: Boolean,
    hasError: Boolean,
): Boolean = !hasMethod && (hasResult || hasError)

/**
 * The event-log line for a frame with no id: a JSON-RPC
 * notification, judged by its raw [method]. Notifications are
 * never answered and never dispatched -- a "command" or
 * "tools/call" sent without an id must not navigate -- but
 * dropping them silently (the old path) hid both the standard
 * MCP handshake step, notifications/initialized, and any
 * mis-sent command, leaving nothing in the diagnostic log to
 * explain why nothing happened. The two notifications this
 * server understands by name are logged as themselves; any
 * other string method is logged ignored with the name bounded
 * ([mcpBoundedEcho], since it comes straight from the peer's
 * frame); a missing, empty, or non-string method is a
 * malformed frame, logged as such. A cancelled notification's
 * params are never echoed: this server sends no requests, so
 * there is no request id of its own to match. The frame shape
 * is judged before the method is named, mirroring
 * [mcpJsonRpcRequestError]: a present "jsonrpc" that is not
 * exactly "2.0", params present but not an object, or a
 * top-level member outside jsonrpc/method/params (a stray
 * "type", "result", or "error" riding along) is malformed,
 * never logged as a clean "agent initialized" -- the log is
 * the only trace a notification leaves, so it must not
 * certify a frame no well-formed sender produced. Missing
 * version/params stay tolerated, as on requests.
 */
internal fun mcpNotificationLog(
    method: Any?,
    version: Any? = null,
    paramsPresent: Boolean = false,
    paramsIsObject: Boolean = false,
    frameKeys: Collection<String> = emptyList(),
): String {
    val malformedShape =
        (version != null && version != "2.0") ||
            (paramsPresent && !paramsIsObject) ||
            frameKeys.any { it !in setOf("jsonrpc", "method", "params") }
    if (malformedShape) return "ignored malformed notification frame"
    return when (method) {
        "notifications/initialized" -> "agent initialized"
        "notifications/cancelled" -> "agent cancelled a request"
        is String ->
            if (method.isEmpty()) {
                "ignored malformed notification frame"
            } else {
                "ignored notification: ${mcpBoundedEcho(method)}"
            }
        else -> "ignored malformed notification frame"
    }
}

/**
 * The JSON-RPC error for a malformed "_meta" member, or null
 * when the call may dispatch. Every method's params may carry
 * MCP's "_meta" object, and no branch ever read it, so a
 * string/number/array "_meta" -- or a progressToken that is a
 * boolean, object, array, or fraction -- was silently accepted
 * as if well-formed: a client asking for progress updates with
 * a token this server could never echo was told the call was
 * fine and then heard nothing. A present "_meta" must be an
 * object (the explicit JSON null sentinel counts as
 * present-and-wrong, since the caller judges by has()), and a
 * present progressToken must be a string or a whole number
 * (org.json may hand back Int, Long, or an integral Double),
 * matching MCP's ProgressToken shape. A missing "_meta" or
 * token stays tolerated, and unknown "_meta" members stay
 * tolerated too: "_meta" is the extensible member by design.
 */
internal fun mcpMetaParamsError(
    metaPresent: Boolean,
    metaIsObject: Boolean,
    progressToken: Any?,
): Pair<Int, String>? =
    when {
        metaPresent && !metaIsObject -> -32602 to "invalid _meta"
        progressToken == null || progressToken is String -> null
        progressToken is Int || progressToken is Long -> null
        progressToken is Double && progressToken.isFinite() && progressToken % 1.0 == 0.0 -> null
        else -> -32602 to "invalid _meta.progressToken"
    }

/** Throw [mcpMetaParamsError] as [IllegalArgumentException]
 * (invalid params, -32602 via [mcpDispatchErrorCode]) when
 * the "_meta" member is malformed; return when it may
 * dispatch. */
internal fun mcpRequireMetaParams(
    metaPresent: Boolean,
    metaIsObject: Boolean,
    progressToken: Any?,
) {
    mcpMetaParamsError(metaPresent, metaIsObject, progressToken)?.let {
        throw IllegalArgumentException(it.second)
    }
}

/**
 * The parameter/argument keys a method or tool actually
 * takes, or null when its keys are not judged here. No
 * branch ever read past the keys it knew, so an unknown key
 * was silently ignored: a typo'd "limt" on events returned
 * the whole log, a "screen" param on status/ping was told
 * the call was fine, and a tools/call "argument" (singular)
 * dropped the real arguments on the floor while
 * teleflip_status still answered. "initialize" stays
 * unjudged (null): its params are the extensible handshake a
 * newer client may extend, like capabilities and "_meta".
 * An unknown method/tool is null too, staying the
 * dispatcher's unknown-method/tool rejection.
 */
internal fun mcpAllowedKeys(name: String): Set<String>? =
    when (name) {
        "ping", "status" -> setOf("_meta")
        "events" -> setOf("_meta", "limit")
        "command" -> setOf("_meta", "action")
        "tools/list" -> setOf("_meta", "cursor")
        "tools/call" -> setOf("_meta", "name", "arguments")
        "teleflip_status" -> emptySet()
        "teleflip_events" -> setOf("limit")
        "teleflip_command" -> setOf("action")
        else -> null
    }

/**
 * The JSON-RPC error for the first of [keys] outside
 * [allowed], or null when every key is taken. The offending
 * key is echoed bounded ([mcpBoundedEcho], since it comes
 * straight from the peer's frame) so the agent can see and
 * fix its typo; invalid params (-32602), never a silent
 * ignore.
 */
internal fun mcpUnknownKeysError(
    keys: Collection<String>,
    allowed: Set<String>,
): Pair<Int, String>? =
    keys.firstOrNull { it !in allowed }?.let {
        -32602 to "unknown parameter: ${mcpBoundedEcho(it)}"
    }

/**
 * A dispatch failure carrying its own JSON-RPC error
 * [code]. Unknown method/tool/action used to go through
 * error(), so all three answered internal-error -32603 --
 * the code for a server bug -- and an agent could not tell
 * "that method does not exist" (JSON-RPC -32601) or "that
 * tool/action value is not one this server takes" (invalid
 * params -32602) from a genuine fault worth retrying.
 */
internal class McpDispatchException(
    val code: Int,
    message: String,
) : Exception(message)

/** The JSON-RPC error code for a dispatch failure: a
 * [McpDispatchException] carries its own, invalid params
 * ([mcpInnerParamsError], thrown as
 * [IllegalArgumentException]) is -32602, anything else the
 * internal-error -32603. */
internal fun mcpDispatchErrorCode(failure: Exception): Int =
    when (failure) {
        is McpDispatchException -> failure.code
        is IllegalArgumentException -> -32602
        else -> -32603
    }

/**
 * The peer-presence value of a relay "relay_peer" control
 * frame, or null when the frame is malformed and must be
 * ignored. Only a real JSON boolean counts: org.json's
 * optBoolean coerces the string "true" to true and defaults
 * every other shape -- a number, an object, a missing field --
 * to false, so a malformed control frame could flip the
 * reported agent presence either way and log a connect or
 * disconnect that never happened. The caller keeps the last
 * well-formed state instead.
 */
internal fun mcpRelayPeerOnline(online: Any?): Boolean? = online as? Boolean

/** What a relay control frame asks for, judged by shape. */
internal enum class McpRelayControl { PEER_ON, PEER_OFF, PEER_MALFORMED, PING, PONG, NONE }

/**
 * Classify a frame's raw "type"/"online" values. Only a
 * string type names a control frame -- optString would
 * stringify a nested object/array type just to fail the
 * match -- and relay_peer only moves presence on a real
 * boolean "online" ([mcpRelayPeerOnline]); anything else
 * with that type is [McpRelayControl.PEER_MALFORMED].
 * JSON-RPC frames (no string type, or an unknown one) are
 * [McpRelayControl.NONE] and fall through to dispatch. A
 * JSON-RPC-shaped frame ([jsonRpcShaped]: it carries any
 * of jsonrpc/id/method/params/result/error, see
 * [mcpIsJsonRpcShaped]) is never a control frame either,
 * whatever its "type" says: control was judged first, so a
 * request that also carried "type":"ping" got a pong while
 * the request itself vanished with no reply under its id,
 * one carrying "type":"relay_peer" flipped reported agent
 * presence instead of being answered, and a response-shaped
 * frame ("result"/"error", no id or method) carrying either
 * type likewise ponged or flipped presence instead of
 * reaching the response-frame ignore. Falling through as
 * NONE lets the request guard reject the stray "type" as
 * an unknown member, id echoed, and the response guard
 * ignore responses; the relay's own control frames carry
 * no JSON-RPC member and are unchanged, extra relay fields
 * included.
 */
internal fun mcpRelayControl(
    type: Any?,
    online: Any?,
    jsonRpcShaped: Boolean = false,
): McpRelayControl =
    when {
        jsonRpcShaped -> McpRelayControl.NONE
        else -> mcpRelayControlType(type, online)
    }

/** Whether [keys] name a JSON-RPC frame: any of the six
 * request/response members. Relay control frames carry
 * none of them. */
internal fun mcpIsJsonRpcShaped(keys: Collection<String>): Boolean = keys.any { it in MCP_JSON_RPC_MEMBERS }

private val MCP_JSON_RPC_MEMBERS = setOf("jsonrpc", "id", "method", "params", "result", "error")

private fun mcpRelayControlType(
    type: Any?,
    online: Any?,
): McpRelayControl =
    when (type as? String) {
        "relay_peer" ->
            when (mcpRelayPeerOnline(online)) {
                true -> McpRelayControl.PEER_ON
                false -> McpRelayControl.PEER_OFF
                null -> McpRelayControl.PEER_MALFORMED
            }
        "ping" -> McpRelayControl.PING
        "pong" -> McpRelayControl.PONG
        else -> McpRelayControl.NONE
    }

/**
 * [value] capped at [maxLength] chars for echoing back to the
 * relay peer in an error message or event log line. Method,
 * tool, and action names come straight from the peer's frame,
 * so an unknown one could be ~256 KB reflected verbatim into
 * the JSON-RPC error reply (and the failure log line) -- the
 * same unbounded-echo class the id guard above closes for
 * ids. Real names are a handful of chars; anything longer is
 * truncated with a trailing ellipsis so the reply stays small
 * and still shows what was rejected.
 */
internal fun mcpBoundedEcho(
    value: String,
    maxLength: Int = 64,
): String =
    if (value.length <= maxLength) {
        value
    } else {
        value.take(maxLength - 3) + "..."
    }

/**
 * True when [text] nests JSON objects/arrays deeper than
 * [maxDepth]. org.json parses by recursive descent, so a frame
 * nested tens of thousands deep (a 256 KB frame holds ~128k
 * open brackets) overflows the relay thread's stack -- and
 * StackOverflowError is an Error, not an Exception, so it
 * escapes both handleText's parse guard and the relay loop's
 * reconnect catch, killing MCP controls silently while the
 * toggle still reads on. Real MCP frames nest a handful of
 * levels. The scan respects string literals and backslash
 * escapes so brackets inside strings never count; unbalanced
 * closers clamp at zero and are left for the parser to reject.
 */
internal fun mcpJsonNestingTooDeep(
    text: String,
    maxDepth: Int = 64,
): Boolean {
    var depth = 0
    var inString = false
    var escaped = false
    for (ch in text) {
        when {
            escaped -> escaped = false
            inString && ch == '\\' -> escaped = true
            ch == '"' -> inString = !inString
            !inString && (ch == '{' || ch == '[') -> {
                depth += 1
                if (depth > maxDepth) return true
            }
            !inString && (ch == '}' || ch == ']') -> if (depth > 0) depth -= 1
        }
    }
    return false
}
