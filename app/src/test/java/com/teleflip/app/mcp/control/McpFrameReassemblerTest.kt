package com.teleflip.app.mcp.control

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test
import javax.net.ssl.SNIHostName

class McpFrameReassemblerTest {
    private fun bytes(text: String): ByteArray = text.toByteArray(Charsets.UTF_8)

    @Test
    fun unfragmentedTextPassesThrough() {
        val reassembler = McpFrameReassembler(MAX)
        assertArrayEquals(bytes("hello"), reassembler.accept(fin = true, opcode = TEXT, payload = bytes("hello")))
    }

    @Test
    fun fragmentedTextReassemblesInOrder() {
        val reassembler = McpFrameReassembler(MAX)
        assertNull(reassembler.accept(fin = false, opcode = TEXT, payload = bytes("{\"type\":")))
        assertNull(reassembler.accept(fin = false, opcode = CONTINUATION, payload = bytes("\"status\"")))
        assertArrayEquals(
            bytes("{\"type\":\"status\"}"),
            reassembler.accept(fin = true, opcode = CONTINUATION, payload = bytes("}")),
        )
    }

    @Test
    fun interleavedPingLeavesPendingMessageUntouched() {
        val reassembler = McpFrameReassembler(MAX)
        assertNull(reassembler.accept(fin = false, opcode = TEXT, payload = bytes("ab")))
        assertNull(reassembler.accept(fin = true, opcode = PING, payload = bytes("x")))
        assertArrayEquals(bytes("abcd"), reassembler.accept(fin = true, opcode = CONTINUATION, payload = bytes("cd")))
    }

    @Test
    fun fragmentedBinaryIsDiscardedAndNextTextIsClean() {
        val reassembler = McpFrameReassembler(MAX)
        assertNull(reassembler.accept(fin = false, opcode = BINARY, payload = bytes("zz")))
        assertNull(reassembler.accept(fin = true, opcode = CONTINUATION, payload = bytes("zz")))
        assertArrayEquals(bytes("ok"), reassembler.accept(fin = true, opcode = TEXT, payload = bytes("ok")))
    }

    @Test
    fun continuationWithNothingPendingThrows() {
        val reassembler = McpFrameReassembler(MAX)
        assertThrows(IllegalStateException::class.java) {
            reassembler.accept(fin = true, opcode = CONTINUATION, payload = bytes("orphan"))
        }
    }

    @Test
    fun newDataFrameWhileFragmentPendingThrows() {
        val reassembler = McpFrameReassembler(MAX)
        assertNull(reassembler.accept(fin = false, opcode = TEXT, payload = bytes("ab")))
        assertThrows(IllegalStateException::class.java) {
            reassembler.accept(fin = true, opcode = TEXT, payload = bytes("cd"))
        }
    }

    @Test
    fun aggregateOverCapThrows() {
        val reassembler = McpFrameReassembler(maxBytes = 4)
        assertNull(reassembler.accept(fin = false, opcode = TEXT, payload = bytes("abc")))
        assertThrows(IllegalStateException::class.java) {
            reassembler.accept(fin = true, opcode = CONTINUATION, payload = bytes("de"))
        }
    }

    @Test
    fun singleFrameOverCapThrows() {
        val reassembler = McpFrameReassembler(maxBytes = 4)
        assertThrows(IllegalStateException::class.java) {
            reassembler.accept(fin = true, opcode = TEXT, payload = bytes("abcde"))
        }
    }

    @Test
    fun fragmentedMessageAgeBudgetBoundsFragmentTrickle() {
        // Each frame is deadline-bounded on its own, but
        // continuations spaced just inside the dead-relay
        // window would keep one unfinished message (and the
        // session) alive indefinitely; total age is bounded
        // from the first fragment however they are spaced.
        val reassembler = McpFrameReassembler(MAX, maxPendingMs = 90_000L)
        assertNull(reassembler.accept(fin = false, opcode = TEXT, payload = bytes("ab"), nowMs = 1_000L))
        assertNull(reassembler.accept(fin = false, opcode = CONTINUATION, payload = bytes("cd"), nowMs = 46_000L))
        assertNull(reassembler.accept(fin = false, opcode = CONTINUATION, payload = bytes("ef"), nowMs = 90_999L))
        assertThrows(IllegalStateException::class.java) {
            reassembler.accept(fin = true, opcode = CONTINUATION, payload = bytes("gh"), nowMs = 91_000L)
        }
    }

    @Test
    fun pendingMessageExpiresWithoutContinuation() {
        // Interleaved pings keep the relay looking alive, so
        // expiry must also fire on control frames and on the
        // relay loop's idle check, not only on continuations.
        val pinged = McpFrameReassembler(MAX, maxPendingMs = 90_000L)
        assertNull(pinged.accept(fin = false, opcode = TEXT, payload = bytes("ab"), nowMs = 0L))
        assertNull(pinged.accept(fin = true, opcode = PING, payload = bytes("x"), nowMs = 89_999L))
        assertThrows(IllegalStateException::class.java) {
            pinged.accept(fin = true, opcode = PING, payload = bytes("x"), nowMs = 90_000L)
        }
        val idle = McpFrameReassembler(MAX, maxPendingMs = 90_000L)
        assertNull(idle.accept(fin = false, opcode = TEXT, payload = bytes("ab"), nowMs = 0L))
        idle.checkPendingAge(89_999L)
        assertThrows(IllegalStateException::class.java) { idle.checkPendingAge(90_000L) }
    }

    @Test
    fun completedMessageClearsPendingAgeBudget() {
        // Finishing inside the budget clears the deadline: a
        // later idle check must not fail a healthy session, and
        // the next fragmented message gets a fresh budget.
        val reassembler = McpFrameReassembler(MAX, maxPendingMs = 90_000L)
        assertNull(reassembler.accept(fin = false, opcode = TEXT, payload = bytes("ab"), nowMs = 0L))
        assertArrayEquals(
            bytes("abcd"),
            reassembler.accept(fin = true, opcode = CONTINUATION, payload = bytes("cd"), nowMs = 89_999L),
        )
        reassembler.checkPendingAge(1_000_000L)
        assertNull(reassembler.accept(fin = false, opcode = TEXT, payload = bytes("xy"), nowMs = 1_000_000L))
        assertArrayEquals(
            bytes("xyz"),
            reassembler.accept(fin = true, opcode = CONTINUATION, payload = bytes("z"), nowMs = 1_089_999L),
        )
    }

    @Test
    fun validServerFrameHeadersPass() {
        // FIN+text, FIN+ping at the 125-byte control cap, and an
        // unfragmented continuation header are all legal.
        validateMcpServerFrame(firstByte = 0x81, masked = false, payloadLength = 5, lengthForm = 5)
        validateMcpServerFrame(firstByte = 0x89, masked = false, payloadLength = 125, lengthForm = 125)
        validateMcpServerFrame(firstByte = 0x00, masked = false, payloadLength = 5, lengthForm = 5)
        // Minimal extended forms: 126 form at its floor and
        // ceiling, 127 form just past the 16-bit ceiling.
        validateMcpServerFrame(firstByte = 0x81, masked = false, payloadLength = 126, lengthForm = 126)
        validateMcpServerFrame(firstByte = 0x81, masked = false, payloadLength = 0xFFFF, lengthForm = 126)
        validateMcpServerFrame(firstByte = 0x81, masked = false, payloadLength = 0x10000, lengthForm = 127)
    }

    @Test
    fun nonMinimalFrameLengthsThrow() {
        // RFC 6455 5.2: the minimal number of length bytes
        // must be used. A small length in an extended form
        // fails the session instead of being accepted.
        assertThrows(IllegalStateException::class.java) {
            validateMcpServerFrame(firstByte = 0x81, masked = false, payloadLength = 5, lengthForm = 126)
        }
        assertThrows(IllegalStateException::class.java) {
            validateMcpServerFrame(firstByte = 0x81, masked = false, payloadLength = 125, lengthForm = 126)
        }
        assertThrows(IllegalStateException::class.java) {
            validateMcpServerFrame(firstByte = 0x81, masked = false, payloadLength = 5, lengthForm = 127)
        }
        assertThrows(IllegalStateException::class.java) {
            validateMcpServerFrame(firstByte = 0x81, masked = false, payloadLength = 0xFFFF, lengthForm = 127)
        }
    }

    @Test
    fun invalidServerFrameHeadersThrow() {
        // Fragmented ping, oversized ping, masked server frame,
        // RSV bit without a negotiated extension, and a reserved
        // opcode each fail the session instead of being answered
        // or silently ignored.
        assertThrows(IllegalStateException::class.java) {
            validateMcpServerFrame(firstByte = 0x09, masked = false, payloadLength = 1, lengthForm = 1)
        }
        assertThrows(IllegalStateException::class.java) {
            validateMcpServerFrame(firstByte = 0x89, masked = false, payloadLength = 126, lengthForm = 126)
        }
        assertThrows(IllegalStateException::class.java) {
            validateMcpServerFrame(firstByte = 0x81, masked = true, payloadLength = 5, lengthForm = 5)
        }
        assertThrows(IllegalStateException::class.java) {
            validateMcpServerFrame(firstByte = 0xC1, masked = false, payloadLength = 5, lengthForm = 5)
        }
        assertThrows(IllegalStateException::class.java) {
            validateMcpServerFrame(firstByte = 0x83, masked = false, payloadLength = 5, lengthForm = 5)
        }
    }

    @Test
    fun unknownOpcodeThrowsInsteadOfBeingIgnored() {
        val reassembler = McpFrameReassembler(MAX)
        assertThrows(IllegalStateException::class.java) {
            reassembler.accept(fin = true, opcode = 3, payload = bytes("x"))
        }
        assertNull(reassembler.accept(fin = true, opcode = PONG, payload = bytes("x")))
    }

    @Test
    fun validClosePayloadsPass() {
        // Empty, bare defined code, code plus UTF-8 reason, and
        // the library/private ranges are all safe to echo.
        validateMcpClosePayload(ByteArray(0))
        validateMcpClosePayload(closePayload(1000))
        validateMcpClosePayload(closePayload(1001, "going away"))
        validateMcpClosePayload(closePayload(1012))
        validateMcpClosePayload(closePayload(3000))
        validateMcpClosePayload(closePayload(4999, "private"))
    }

    @Test
    fun invalidClosePayloadsThrow() {
        // One-byte payload, reserved codes that must never be
        // sent (1005/1006/1015 among them), out-of-range codes,
        // and a non-UTF-8 reason each fail instead of being
        // echoed back to the relay.
        assertThrows(IllegalStateException::class.java) {
            validateMcpClosePayload(byteArrayOf(0x03))
        }
        for (code in listOf(999, 1004, 1005, 1006, 1015, 1016, 2999, 5000)) {
            assertThrows(IllegalStateException::class.java) {
                validateMcpClosePayload(closePayload(code))
            }
        }
        assertThrows(IllegalStateException::class.java) {
            validateMcpClosePayload(closePayload(1000) + byteArrayOf(0xFF.toByte()))
        }
    }

    @Test
    fun validTextMessagesDecodeStrictly() {
        // Plain ASCII, multi-byte text, and a codepoint split
        // across a fragment boundary (legal: validation runs on
        // the assembled message, not per fragment) all decode.
        assertEquals("hello", decodeMcpTextMessage(bytes("hello")))
        assertEquals("héllo 🦝", decodeMcpTextMessage(bytes("héllo 🦝")))
        val reassembler = McpFrameReassembler(MAX)
        val split = bytes("héllo")
        assertNull(reassembler.accept(fin = false, opcode = TEXT, payload = split.copyOfRange(0, 2)))
        val complete = reassembler.accept(fin = true, opcode = CONTINUATION, payload = split.copyOfRange(2, split.size))
        assertEquals("héllo", decodeMcpTextMessage(complete!!))
    }

    @Test
    fun invalidUtf8TextMessagesThrow() {
        // A lone 0xFF, a truncated two-byte sequence, an overlong
        // encoding, and a UTF-8-encoded surrogate each fail the
        // session instead of decoding with replacement chars.
        for (
        payload in
        listOf(
            byteArrayOf(0xFF.toByte()),
            byteArrayOf(0xC3.toByte()),
            byteArrayOf(0xC0.toByte(), 0x80.toByte()),
            byteArrayOf(0xED.toByte(), 0xA0.toByte(), 0x80.toByte()),
            bytes("{\"type\":") + byteArrayOf(0xFF.toByte()),
        )
        ) {
            assertThrows(IllegalStateException::class.java) {
                decodeMcpTextMessage(payload)
            }
        }
    }

    private fun closePayload(
        code: Int,
        reason: String = "",
    ): ByteArray = byteArrayOf((code ushr 8).toByte(), code.toByte()) + reason.toByteArray(Charsets.UTF_8)

    @Test
    fun validHandshakePasses() {
        // RFC 6455 section 1.3 worked example key/accept pair.
        assertEquals("s3pPLMBiTxaQ9kYGzzhZRbK+xOo=", mcpWebSocketAccept(EXAMPLE_NONCE))
        validateMcpHandshake(handshakeHead(), EXAMPLE_NONCE)
    }

    @Test
    fun invalidHandshakesThrow() {
        // A 401 whose head merely contains " 101" passed the old
        // substring check; so did a 101 with a wrong accept, a
        // missing Connection token, or an unoffered extension.
        assertThrows(IllegalStateException::class.java) {
            validateMcpHandshake(
                handshakeHead(status = "HTTP/1.1 401 Unauthorized", extra = "X-Trace: node 101\r\n"),
                EXAMPLE_NONCE,
            )
        }
        assertThrows(IllegalStateException::class.java) {
            validateMcpHandshake(handshakeHead(accept = "AAAAAAAAAAAAAAAAAAAAAAAAAAA="), EXAMPLE_NONCE)
        }
        assertThrows(IllegalStateException::class.java) {
            validateMcpHandshake(handshakeHead(connection = "keep-alive"), EXAMPLE_NONCE)
        }
        assertThrows(IllegalStateException::class.java) {
            validateMcpHandshake(handshakeHead(extra = "Sec-WebSocket-Extensions: permessage-deflate\r\n"), EXAMPLE_NONCE)
        }
    }

    @Test
    fun relaySslParametersVerifyHostnameAndSendSni() {
        // A raw SSLSocket does not verify the certificate
        // against the host; without HTTPS endpoint identification
        // any valid certificate could impersonate the relay and
        // collect the room bearer token.
        val params = mcpRelaySslParameters("relay.example.com")
        assertEquals("HTTPS", params.endpointIdentificationAlgorithm)
        assertEquals(listOf(SNIHostName("relay.example.com")), params.serverNames)
    }

    @Test
    fun readDeadlineBoundsWholePhaseNotEachByte() {
        // Per-read socket timeouts reset on every byte, so a
        // trickling relay could hold the handshake or one frame
        // open indefinitely; the deadline is absolute from the
        // phase start however the bytes are spaced.
        val deadline = McpReadDeadline(startedAtMs = 1_000L, budgetMs = 90_000L, what = "relay handshake")
        assertEquals(90_000L, deadline.remainingMs(1_000L))
        assertEquals(1L, deadline.remainingMs(90_999L))
        deadline.check(90_999L)
        assertThrows(IllegalStateException::class.java) { deadline.check(91_000L) }
        assertThrows(IllegalStateException::class.java) { deadline.remainingMs(200_000L) }
    }

    @Test
    fun readDeadlineTrickleStillExpires() {
        // One byte every 9 s inside a 10 s read tick never trips
        // a per-read timeout; cumulative time still expires.
        val deadline = McpReadDeadline(startedAtMs = 0L, budgetMs = 90_000L, what = "relay frame")
        var now = 0L
        repeat(9) {
            now += 9_000L
            deadline.check(now)
        }
        assertThrows(IllegalStateException::class.java) { deadline.check(now + 9_000L) }
    }

    @Test
    fun jsonNestingDepthGuard() {
        // org.json recurses per nesting level; a deeply nested
        // frame overflows the relay thread stack with an Error
        // no parse guard catches. Ordinary frames pass, brackets
        // inside strings never count, depth at the cap passes.
        assertFalse(mcpJsonNestingTooDeep("{\"id\":1,\"params\":{\"arguments\":{\"action\":\"back\"}}}"))
        assertFalse(mcpJsonNestingTooDeep("[".repeat(64) + "]".repeat(64)))
        assertTrue(mcpJsonNestingTooDeep("[".repeat(65)))
        assertTrue(mcpJsonNestingTooDeep("{\"a\":" + "[".repeat(100_000)))
        assertFalse(mcpJsonNestingTooDeep("{\"a\":\"" + "[".repeat(100_000) + "\"}"))
        assertFalse(mcpJsonNestingTooDeep("{\"a\":\"\\\"[[[[\"}"))
        assertFalse(mcpJsonNestingTooDeep("]]]]]]]]]]" + "[".repeat(64)))
    }

    @Test
    fun jsonRpcIdEchoShape() {
        // Only string/number ids may dispatch or be echoed: an
        // object/array/boolean id is an invalid request, an
        // overlong string id echoes ~256 KB back, and a
        // non-finite number id throws inside org.json while
        // serializing the reply, dropping the relay session.
        assertEquals(1, mcpEchoableJsonRpcId(1))
        assertEquals(1L, mcpEchoableJsonRpcId(1L))
        assertEquals(1.5, mcpEchoableJsonRpcId(1.5))
        assertEquals("req-1", mcpEchoableJsonRpcId("req-1"))
        assertEquals("x".repeat(128), mcpEchoableJsonRpcId("x".repeat(128)))
        assertNull(mcpEchoableJsonRpcId("x".repeat(129)))
        assertNull(mcpEchoableJsonRpcId(true))
        assertNull(mcpEchoableJsonRpcId(listOf(1, 2)))
        assertNull(mcpEchoableJsonRpcId(mapOf("a" to 1)))
        assertNull(mcpEchoableJsonRpcId(Double.POSITIVE_INFINITY))
        assertNull(mcpEchoableJsonRpcId(Double.NaN))
        assertNull(mcpEchoableJsonRpcId(null))
    }

    @Test
    fun boundedEchoCapsReflectedNames() {
        // Unknown method/tool/action names come from the peer's
        // frame and were reflected verbatim into the error
        // reply: a ~256 KB name echoed ~256 KB back. Short
        // names pass through untouched, the cap boundary is
        // exact, and anything longer truncates with "...".
        assertEquals("tools/call", mcpBoundedEcho("tools/call"))
        assertEquals("", mcpBoundedEcho(""))
        assertEquals("x".repeat(64), mcpBoundedEcho("x".repeat(64)))
        assertEquals("x".repeat(61) + "...", mcpBoundedEcho("x".repeat(65)))
        assertEquals(64, mcpBoundedEcho("x".repeat(256 * 1024)).length)
        assertEquals("y".repeat(256), mcpBoundedEcho("y".repeat(256), 256))
        assertEquals("y".repeat(253) + "...", mcpBoundedEcho("y".repeat(257), 256))
    }

    @Test
    fun jsonRpcRequestShape() {
        // A non-string method was coerced to text by optString
        // and non-object params silently became an empty
        // object, so malformed frames still dispatched. Only a
        // string method with absent-or-object params may run;
        // an empty-string method is well-formed (unknown
        // method is the dispatcher's rejection, not this one).
        assertNull(mcpJsonRpcRequestError(null, idValid = true, "status", paramsPresent = false, paramsIsObject = false))
        assertNull(mcpJsonRpcRequestError(null, idValid = true, "tools/call", paramsPresent = true, paramsIsObject = true))
        assertNull(mcpJsonRpcRequestError(null, idValid = true, "", paramsPresent = false, paramsIsObject = false))
        // A present "jsonrpc" member must be exactly "2.0"; a
        // missing one (null here) stays tolerated above.
        assertNull(mcpJsonRpcRequestError("2.0", idValid = true, "status", paramsPresent = false, paramsIsObject = false))
        val invalidVersion = -32600 to "invalid jsonrpc version"
        assertEquals(invalidVersion, mcpJsonRpcRequestError("1.0", idValid = true, "status", paramsPresent = false, paramsIsObject = false))
        assertEquals(invalidVersion, mcpJsonRpcRequestError(2.0, idValid = true, "status", paramsPresent = false, paramsIsObject = false))
        assertEquals(invalidVersion, mcpJsonRpcRequestError(true, idValid = true, "status", paramsPresent = false, paramsIsObject = false))
        assertEquals(invalidVersion, mcpJsonRpcRequestError("null-sentinel", idValid = true, "status", paramsPresent = false, paramsIsObject = false))
        val invalidMethod = -32600 to "invalid method"
        assertEquals(invalidMethod, mcpJsonRpcRequestError(null, idValid = true, null, paramsPresent = false, paramsIsObject = false))
        assertEquals(invalidMethod, mcpJsonRpcRequestError(null, idValid = true, 123, paramsPresent = false, paramsIsObject = false))
        assertEquals(invalidMethod, mcpJsonRpcRequestError(null, idValid = true, true, paramsPresent = true, paramsIsObject = true))
        assertEquals(invalidMethod, mcpJsonRpcRequestError(null, idValid = true, listOf("status"), paramsPresent = false, paramsIsObject = false))
        assertEquals(invalidMethod, mcpJsonRpcRequestError(null, idValid = true, mapOf("m" to "status"), paramsPresent = false, paramsIsObject = false))
        val invalidParams = -32602 to "invalid params"
        assertEquals(invalidParams, mcpJsonRpcRequestError(null, idValid = true, "status", paramsPresent = true, paramsIsObject = false))
        // An invalid id is judged first, then method shape
        // before params shape; the error reply echoes a legal
        // id and falls back to the null sentinel without one.
        assertEquals(-32600 to "invalid id", mcpJsonRpcRequestError(null, idValid = false, 123, paramsPresent = true, paramsIsObject = false))
        assertEquals(invalidMethod, mcpJsonRpcRequestError(null, idValid = true, 123, paramsPresent = true, paramsIsObject = false))
        assertEquals(7, mcpJsonRpcReplyId(7, "null-sentinel"))
        assertEquals("null-sentinel", mcpJsonRpcReplyId(null, "null-sentinel"))
        // A top-level member outside jsonrpc/id/method/params
        // was silently ignored: a typo'd "param" dropped the
        // real params while status still answered, and a
        // request carrying result/error dispatched as a
        // command. Known members pass; anything else is an
        // invalid request naming the member, echoed bounded.
        assertNull(mcpJsonRpcRequestError("2.0", true, "status", true, true, listOf("jsonrpc", "params")))
        assertEquals(
            -32600 to "unknown member: param",
            mcpJsonRpcRequestError(
                null,
                idValid = true,
                "status",
                paramsPresent = false,
                paramsIsObject = false,
                frameKeys = listOf("id", "method", "param"),
            ),
        )
        assertEquals(
            -32600 to "unknown member: result",
            mcpJsonRpcRequestError(
                null,
                idValid = true,
                "command",
                paramsPresent = true,
                paramsIsObject = true,
                frameKeys = listOf("id", "method", "params", "result"),
            ),
        )
        assertEquals(
            -32600 to "unknown member: " + "x".repeat(61) + "...",
            mcpJsonRpcRequestError(
                null,
                idValid = true,
                "status",
                paramsPresent = false,
                paramsIsObject = false,
                frameKeys = listOf("id", "method", "x".repeat(200)),
            ),
        )
        // A frame that is not a JSON object used to be
        // silently dropped: a batch array (MCP removed
        // batching), a bare value, or malformed JSON left
        // the agent waiting forever. Well-formed non-objects
        // are invalid requests, the rest parse errors, both
        // answered with id null.
        val batch = -32600 to "invalid request: batch not supported"
        listOf("[{\"id\":1,\"method\":\"status\"}]", " [] ").forEach { assertEquals(batch, mcpUnparseableFrameError(it)) }
        val notObject = -32600 to "invalid request: frame must be a JSON object"
        listOf("\"status\"", "42", "-1.5e3", "true", "null").forEach { assertEquals(notObject, mcpUnparseableFrameError(it)) }
        val parseError = -32700 to "parse error: invalid JSON syntax"
        listOf("", "hello", "{bad json", "[{\"id\":1}", "NaN", "12x").forEach { assertEquals(parseError, mcpUnparseableFrameError(it)) }
        // JSONObject ignores everything after the first
        // closing brace, so trailing garbage dispatched and
        // a second concatenated frame vanished silently.
        listOf("""{"id":1,"method":"ping"} x""", """{"id":1}{"id":2}""", """ {"a":{"b":[1,2]}} x""").forEach { assertTrue(mcpHasTrailingFrameContent(it)) }
        listOf("""{"id":1,"method":"ping"}""", " {\"id\":1} \n\t", """{"method":"a}b\"}c"}""", """{"id":1""", "[{\"id\":1}] x", "")
            .forEach { assertFalse(mcpHasTrailingFrameContent(it)) }
        assertEquals(-32700 to "parse error: trailing content", mcpUnparseableFrameError("""{"id":1} x"""))
        // org.json keeps the last duplicated member: a repeated method/action silently replaced the first.
        // Names compare decoded; sibling objects may reuse a name; malformed JSON is no duplicate report.
        assertEquals("method", mcpDuplicateJsonMember("""{"id":1,"method":"status","method":"command"}"""))
        assertEquals("action", mcpDuplicateJsonMember("""{"params":{"arguments":{"action":"back","action":"home"}}}"""))
        assertEquals("id", mcpDuplicateJsonMember("{\"id\":1,\"\\u0069d\":2}"))
        assertEquals("a", mcpDuplicateJsonMember("""[{"a":1},{"a":2,"a":3}]"""))
        listOf("""{"id":1,"method":"ping","params":{}}""", """{"a":{"x":1},"b":{"x":2}}""", """{"method":"a\",\"method\":\"b"}""", """{"id":1""", "")
            .forEach { assertEquals(null, mcpDuplicateJsonMember(it)) }
        assertEquals(-32700 to "parse error: duplicate member: method", mcpUnparseableFrameError("""{"method":"status","method":"command"}"""))
        // org.json accepts non-JSON (single quotes, unquoted names, trailing commas, comments, +1/01/.5/hex, unpaired surrogates) dispatched; strict pass.
        listOf("""{"id":1,"method":"ping","params":{}}""", " \t\r\n{\"a\":[1,-2.5E-3,\"x\"]} ", "{}").forEach { assertFalse(mcpHasNonStrictJsonSyntax(it)) }
        listOf("""{"params":{"arguments":{"action":"back"}},"limit":-0}""", "{\"\\u0069d\":1}", "[]", """{"method":"\ud83d\ude00"}""", """{"\ud83d\ude00":1}""")
            .forEach { assertFalse(mcpHasNonStrictJsonSyntax(it)) }
        listOf("{'id':1,'method':'ping'}", "{id:1}", """{"method":ping}""", """{"id":1,}""", "[1,2,]").forEach { assertTrue(mcpHasNonStrictJsonSyntax(it)) }
        listOf("""{"id"=1}""", """{"id"=>1}""", """{"id":1;"method":"ping"}""", """{/*x*/"id":1}""").forEach { assertTrue(mcpHasNonStrictJsonSyntax(it)) }
        listOf("""{"id":+1}""", """{"id":01}""", """{"id":.5}""", """{"id":1.}""", """{"id":0x10}""", """{"m":"\ud800"}""", """{"id":${DIGITS_64}1}""")
            .forEach { assertTrue(mcpHasNonStrictJsonSyntax(it)) }
        listOf("""{"id":NaN}""", """{"id":Infinity}""", """{"method":"a\xb"}""", """{"m":"\udc00"}""", """{"m":"\ud800x"}""")
            .forEach { assertTrue(mcpHasNonStrictJsonSyntax(it)) }
        listOf(
            "{\"method\":\"a\\u12\"}",
            "{\"method\":\"a\nb\"}",
            "{\"id\":\u000C1}",
            """{"m":"\ud800\ud800"}""",
            """{"m":"\ud800\n"}""",
            """{"\udfff":1}""",
            """{"id":1e$DIGITS_64}""",
            """{"id":-$DIGITS_64}""",
        ).forEach { assertTrue(mcpHasNonStrictJsonSyntax(it)) }
        // Oversized (>64-char) numbers above; 64-char boundary stays strict. ~256 KB of digits would echo as id.
        assertFalse(mcpHasNonStrictJsonSyntax("""{"id":$DIGITS_64}"""))
        assertEquals(parseError, mcpUnparseableFrameError("""{"id":${"1".repeat(100)},"method":"ping"}"""))
        assertEquals(parseError, mcpUnparseableFrameError("{'method':'ping'}"))
        assertEquals(parseError, mcpUnparseableFrameError("""{"m":"\ud800"}"""))
    }

    @Test
    fun innerParamsShape() {
        // One level down from the request guard, optString
        // coerced a non-string action/tool name to text and
        // optJSONObject emptied non-object arguments, so a
        // malformed teleflip_status call still answered and a
        // bad action failed as an internal error. Only a
        // string action/name with absent-or-object arguments
        // may run; empty/unknown strings stay the
        // dispatcher's rejection, and the action is judged
        // only for the command method/tool.
        assertNull(mcpInnerParamsError("command", null, false, false, "up"))
        assertNull(mcpInnerParamsError("command", null, false, false, ""))
        assertNull(mcpInnerParamsError("status", 123, true, false, null))
        assertNull(mcpInnerParamsError("tools/call", "teleflip_status", false, false, null))
        assertNull(mcpInnerParamsError("tools/call", "teleflip_events", true, true, 123))
        assertNull(mcpInnerParamsError("tools/call", "nope", false, false, null))
        assertNull(mcpInnerParamsError("tools/call", "teleflip_command", true, true, "back"))
        val invalidAction = -32602 to "invalid action"
        assertEquals(invalidAction, mcpInnerParamsError("command", null, false, false, null))
        assertEquals(invalidAction, mcpInnerParamsError("command", null, false, false, 123))
        assertEquals(invalidAction, mcpInnerParamsError("command", null, false, false, true))
        assertEquals(invalidAction, mcpInnerParamsError("tools/call", "teleflip_command", false, false, null))
        assertEquals(invalidAction, mcpInnerParamsError("tools/call", "teleflip_command", true, true, listOf("up")))
        val invalidName = -32602 to "invalid tool name"
        assertEquals(invalidName, mcpInnerParamsError("tools/call", null, false, false, null))
        assertEquals(invalidName, mcpInnerParamsError("tools/call", 123, true, false, null))
        val invalidArguments = -32602 to "invalid arguments"
        assertEquals(invalidArguments, mcpInnerParamsError("tools/call", "teleflip_status", true, false, null))
        assertEquals(invalidArguments, mcpInnerParamsError("tools/call", "teleflip_command", true, false, "up"))
        // Invalid params maps to -32602, other dispatch
        // failures stay internal-error -32603. Unknown
        // method/tool/action carry their own codes (-32601
        // method not found, -32602 invalid params) instead
        // of masquerading as a server fault.
        assertEquals(-32602, mcpDispatchErrorCode(IllegalArgumentException("invalid action")))
        assertEquals(-32601, mcpDispatchErrorCode(McpDispatchException(-32601, "unknown method: nope")))
        assertEquals(-32602, mcpDispatchErrorCode(McpDispatchException(-32602, "unknown tool: nope")))
        assertEquals(-32602, mcpDispatchErrorCode(McpDispatchException(-32602, "action not allowed: nope")))
        assertEquals(-32603, mcpDispatchErrorCode(IllegalStateException("boom")))
        mcpRequireInnerParams("command", null, false, false, "up")
        assertThrows(IllegalArgumentException::class.java) { mcpRequireInnerParams("command", null, false, false, 123) }
        assertThrows(IllegalArgumentException::class.java) {
            mcpRequireInnerParams("tools/call", "teleflip_status", true, false, null)
        }
    }

    @Test
    fun initializeParamsShape() {
        // The initialize branch never read its params, so a
        // malformed handshake still got a success reply. A
        // present protocolVersion must be a string (any
        // string negotiates to the server's version) and
        // capabilities/clientInfo, when present, objects;
        // missing members stay tolerated for simple clients.
        assertNull(mcpInitializeParamsError(null, false, false, false, false))
        assertNull(mcpInitializeParamsError("2025-03-26", true, true, true, true))
        assertNull(mcpInitializeParamsError("2024-11-05", false, false, false, false))
        assertNull(mcpInitializeParamsError("", true, true, false, false))
        val invalidVersion = -32602 to "invalid protocolVersion"
        assertEquals(invalidVersion, mcpInitializeParamsError(20250326, false, false, false, false))
        assertEquals(invalidVersion, mcpInitializeParamsError(true, true, true, true, true))
        assertEquals(invalidVersion, mcpInitializeParamsError(mapOf("v" to "2025-03-26"), false, false, false, false))
        // The explicit JSON null sentinel is a non-string
        // object here, so it is present-and-wrong too.
        assertEquals(invalidVersion, mcpInitializeParamsError(Any(), false, false, false, false))
        val invalidCapabilities = -32602 to "invalid capabilities"
        assertEquals(invalidCapabilities, mcpInitializeParamsError("2025-03-26", true, false, false, false))
        assertEquals(invalidCapabilities, mcpInitializeParamsError(null, true, false, true, false))
        val invalidClientInfo = -32602 to "invalid clientInfo"
        assertEquals(invalidClientInfo, mcpInitializeParamsError("2025-03-26", true, true, true, false))
        // protocolVersion is judged before the object members.
        assertEquals(invalidVersion, mcpInitializeParamsError(123, true, false, true, false))
        // clientInfo inner name/version: present-but-wrong is
        // invalid, missing or string is tolerated.
        assertNull(mcpInitializeParamsError("2025-03-26", true, true, true, true, "agent", "1.0"))
        assertNull(mcpInitializeParamsError("2025-03-26", true, true, true, true, null, null))
        val invalidName = -32602 to "invalid clientInfo.name"
        assertEquals(invalidName, mcpInitializeParamsError("2025-03-26", true, true, true, true, 42, "1.0"))
        assertEquals(invalidName, mcpInitializeParamsError(null, false, false, true, true, Any(), null))
        val invalidClientVersion = -32602 to "invalid clientInfo.version"
        assertEquals(invalidClientVersion, mcpInitializeParamsError("2025-03-26", true, true, true, true, "agent", 1.0))
        // clientInfo itself is judged before its inner members.
        assertEquals(invalidClientInfo, mcpInitializeParamsError("2025-03-26", true, true, true, false, 42, 1.0))
        mcpRequireInitializeParams("2025-03-26", true, true, true, true, "agent", "1.0")
        assertThrows(IllegalArgumentException::class.java) {
            mcpRequireInitializeParams("2025-03-26", true, true, true, true, true, "1.0")
        }
        mcpRequireInitializeParams("2025-03-26", true, true, true, true)
        assertThrows(IllegalArgumentException::class.java) { mcpRequireInitializeParams(123, false, false, false, false) }
        assertThrows(IllegalArgumentException::class.java) { mcpRequireInitializeParams(null, false, false, true, false) }
        assertClientInfoInnerShape()
    }

    @Test
    fun capabilitiesInnerShape() {
        // Capabilities was judged object-or-not, but its known
        // inner members were never read: a numeric sampling or
        // a string roots.listChanged passed the handshake.
        // Missing members stay tolerated.
        assertNull(mcpCapabilitiesError(null))
        assertNull(
            mcpCapabilitiesError(
                true,
                "experimental" to true,
                "sampling" to true,
                "elicitation" to null,
                "roots" to true,
            ),
        )
        assertNull(mcpCapabilitiesError(false, "roots" to true))
        assertEquals(
            -32602 to "invalid capabilities.sampling",
            mcpCapabilitiesError(null, "experimental" to true, "sampling" to false),
        )
        assertEquals(
            -32602 to "invalid capabilities.roots",
            mcpCapabilitiesError(null, "roots" to false),
        )
        // Members are judged in order, before listChanged.
        assertEquals(
            -32602 to "invalid capabilities.experimental",
            mcpCapabilitiesError("yes", "experimental" to false, "sampling" to false),
        )
        val invalidListChanged = -32602 to "invalid capabilities.roots.listChanged"
        // The explicit JSON null sentinel (Any) is a
        // non-boolean object here, present-and-wrong too.
        listOf<Any?>("true", 1, Any()).forEach { assertEquals(invalidListChanged, mcpCapabilitiesError(it, "roots" to true)) }
        mcpRequireCapabilities(true, "sampling" to true, "roots" to true)
        assertThrows(IllegalArgumentException::class.java) {
            mcpRequireCapabilities(null, "elicitation" to false)
        }
    }

    @Test
    fun relayPeerOnlineShape() {
        // Only a real JSON boolean moves peer presence; every
        // shape optBoolean coerced or defaulted is malformed.
        listOf(true, false).forEach { assertEquals(it, mcpRelayPeerOnline(it)) }
        listOf<Any?>("true", "false", 1, 0, null, listOf(true), mapOf("online" to true)).forEach {
            assertNull(mcpRelayPeerOnline(it))
        }
        // Control classification: string type only, boolean
        // online only; JSON-RPC shapes fall through as NONE.
        assertEquals(McpRelayControl.PEER_ON, mcpRelayControl("relay_peer", true))
        assertEquals(McpRelayControl.PEER_OFF, mcpRelayControl("relay_peer", false))
        listOf<Any?>("true", null).forEach { assertEquals(McpRelayControl.PEER_MALFORMED, mcpRelayControl("relay_peer", it)) }
        listOf("ping" to McpRelayControl.PING, "pong" to McpRelayControl.PONG).forEach { assertEquals(it.second, mcpRelayControl(it.first, null)) }
        listOf<Any?>(null, 123, "status").forEach { assertEquals(McpRelayControl.NONE, mcpRelayControl(it, true)) }
        // JSON-RPC-shaped (any of jsonrpc/id/method/params/
        // result/error present): never control, whatever
        // "type" says -- a response-shaped ping must not pong
        // and a response-shaped relay_peer must not flip
        // presence. Pure control, extra relay fields included,
        // is unchanged.
        listOf("ping" to null, "pong" to null, "relay_peer" to true, "relay_peer" to false).forEach { (type, online) ->
            assertEquals(McpRelayControl.NONE, mcpRelayControl(type, online, jsonRpcShaped = true))
        }
        assertEquals(McpRelayControl.PING, mcpRelayControl("ping", null, jsonRpcShaped = false))
        listOf("jsonrpc", "id", "method", "params", "result", "error").forEach {
            assertEquals(true, mcpIsJsonRpcShaped(listOf("type", it)))
        }
        listOf(listOf("type"), listOf("type", "online"), listOf("type", "peer"), emptyList()).forEach {
            assertEquals(false, mcpIsJsonRpcShaped(it))
        }
    }

    @Test
    fun toolsListCursorMetaAndUnknownKeysAreJudged() {
        // Missing/empty cursor: the single page answers.
        listOf<Any?>(null, "").forEach { assertNull(mcpToolsListParamsError(it)) }
        mcpRequireToolsListParams(null)
        // Present-but-wrong or never-issued cursor: invalid
        // params, never the first page silently again. The
        // explicit JSON null sentinel arrives as a non-null
        // object from JSONObject.opt, judged like any other
        // non-string here.
        listOf<Any?>("page-2", 2, true, listOf("x"), mapOf("cursor" to "x")).forEach {
            assertEquals(-32602 to "invalid cursor", mcpToolsListParamsError(it))
        }
        assertThrows(IllegalArgumentException::class.java) {
            mcpRequireToolsListParams("page-2")
        }
        // "_meta" rides on any method's params: missing "_meta"
        // or missing progressToken is tolerated, and a string or
        // whole-number token (Int/Long/integral Double from
        // org.json) is the MCP ProgressToken shape.
        assertNull(mcpMetaParamsError(false, false, null))
        assertNull(mcpMetaParamsError(true, true, null))
        assertNull(mcpMetaParamsError(true, true, "tok-1"))
        assertNull(mcpMetaParamsError(true, true, 7))
        assertNull(mcpMetaParamsError(true, true, 7L))
        assertNull(mcpMetaParamsError(true, true, 7.0))
        mcpRequireMetaParams(true, true, "tok-1")
        // Present-but-wrong "_meta": invalid params, never a
        // silent success. The explicit JSON null sentinel arrives
        // as present-but-not-an-object from the caller's has() /
        // optJSONObject() judging.
        assertEquals(-32602 to "invalid _meta", mcpMetaParamsError(true, false, null))
        // Present-but-wrong progressToken: boolean, fraction,
        // non-finite, array, object, and the JSON null sentinel
        // (a non-null object from JSONObject.opt).
        val invalidToken = -32602 to "invalid _meta.progressToken"
        for (bad in listOf<Any>(true, 2.5, Double.NaN, Double.POSITIVE_INFINITY, listOf("tok"), mapOf("token" to "tok"), Any())) {
            assertEquals(invalidToken, mcpMetaParamsError(true, true, bad))
        }
        assertThrows(IllegalArgumentException::class.java) {
            mcpRequireMetaParams(true, false, null)
        }
        assertThrows(IllegalArgumentException::class.java) {
            mcpRequireMetaParams(true, true, true)
        }
        // Unknown param/argument keys were silently ignored:
        // a typo'd "limt" returned the whole event log and a
        // tools/call "argument" dropped the real arguments.
        // Known keys (incl. "_meta" on any method) pass;
        // anything else is invalid params naming the key,
        // echoed bounded like every peer name.
        assertNull(mcpUnknownKeysError(listOf("_meta"), mcpAllowedKeys("ping")!!))
        assertNull(mcpUnknownKeysError(listOf("_meta", "limit"), mcpAllowedKeys("events")!!))
        assertNull(mcpUnknownKeysError(listOf("action"), mcpAllowedKeys("teleflip_command")!!))
        assertNull(mcpUnknownKeysError(emptyList(), mcpAllowedKeys("teleflip_status")!!))
        assertEquals(-32602 to "unknown parameter: screen", mcpUnknownKeysError(listOf("screen"), mcpAllowedKeys("status")!!))
        assertEquals(-32602 to "unknown parameter: limt", mcpUnknownKeysError(listOf("limt"), mcpAllowedKeys("teleflip_events")!!))
        assertEquals(-32602 to "unknown parameter: argument", mcpUnknownKeysError(listOf("name", "argument"), mcpAllowedKeys("tools/call")!!))
        assertEquals(
            -32602 to "unknown parameter: " + "x".repeat(61) + "...",
            mcpUnknownKeysError(listOf("x".repeat(200)), mcpAllowedKeys("ping")!!),
        )
        // Initialize stays extensible and unknown methods/tools
        // stay the dispatcher's rejection: no key judging.
        assertNull(mcpAllowedKeys("initialize"))
        assertNull(mcpAllowedKeys("nope"))
        // The tools/call path enforces it: an argument the tool
        // does not take never reaches a silent success.
        mcpRequireInnerParams("tools/call", "teleflip_events", true, true, null, listOf("limit"))
        assertThrows(IllegalArgumentException::class.java) {
            mcpRequireInnerParams("tools/call", "teleflip_status", true, true, null, listOf("limit"))
        }
        assertThrows(IllegalArgumentException::class.java) {
            mcpRequireInnerParams("tools/call", "teleflip_command", true, true, "back", listOf("action", "screen"))
        }
    }

    @Test
    fun responseFramesAreNotAnswered() {
        // Result/error with no method: a response, ignored
        // outright instead of an "invalid method" reply that
        // could ping-pong error responses over the relay.
        assertEquals(true, mcpIsResponseFrame(false, true, false))
        assertEquals(true, mcpIsResponseFrame(false, false, true))
        assertEquals(true, mcpIsResponseFrame(false, true, true))
        // A method makes it request-shaped, whatever else
        // rides along (the request guard rejects result/error
        // as unknown members); neither method nor
        // result/error stays the
        // invalid request the request guard rejects.
        assertEquals(false, mcpIsResponseFrame(true, true, false))
        assertEquals(false, mcpIsResponseFrame(true, false, true))
        assertEquals(false, mcpIsResponseFrame(true, false, false))
        assertEquals(false, mcpIsResponseFrame(false, false, false))
    }

    @Test
    fun eventsLimitShapeIsJudged() {
        // Missing limit: the whole retained log, as before.
        assertEquals(200, mcpEventsLimit(null, 200))
        // Positive whole numbers cap the answer; asking for
        // more than is retained caps at the maximum.
        assertEquals(1, mcpEventsLimit(1, 200))
        assertEquals(5, mcpEventsLimit(5L, 200))
        assertEquals(5, mcpEventsLimit(5.0, 200))
        assertEquals(200, mcpEventsLimit(10_000, 200))
        // Present-but-wrong: invalid params, never a silent
        // whole log. The explicit JSON null sentinel arrives
        // as a non-null object from JSONObject.opt.
        for (bad in listOf<Any>(0, -1, 2.5, Double.NaN, "5", true, listOf(5), mapOf("limit" to 5))) {
            assertThrows(IllegalArgumentException::class.java) {
                mcpEventsLimit(bad, 200)
            }
        }
    }

    @Test
    fun notificationFramesAreLoggedNotDispatched() {
        // The standard MCP handshake step and cancellation are
        // named; neither is answered or dispatched.
        val named = mapOf("notifications/initialized" to "agent initialized", "notifications/cancelled" to "agent cancelled a request")
        for ((method, log) in named) assertEquals(log, mcpNotificationLog(method))
        // Any other string method -- including a command sent
        // without an id, which must never navigate -- is logged
        // ignored, name bounded like every peer echo.
        for (m in listOf("command", "notifications/progress")) assertEquals("ignored notification: $m", mcpNotificationLog(m))
        assertEquals("ignored notification: " + "x".repeat(61) + "...", mcpNotificationLog("x".repeat(200)))
        // Missing/empty/non-string method (JSON null sentinel
        // included): malformed.
        val malformed = "ignored malformed notification frame"
        for (bad in listOf<Any?>(null, "", 2, true, mapOf("method" to "command"))) assertEquals(malformed, mcpNotificationLog(bad))
        // Shape judged before naming: wrong version, non-object
        // params, or stray member is malformed, never initialized.
        assertEquals("agent initialized", mcpNotificationLog("notifications/initialized", "2.0", true, true, listOf("jsonrpc", "method", "params")))
        for (v in listOf<Any>("1.0", 2)) assertEquals(malformed, mcpNotificationLog("notifications/initialized", v))
        assertEquals(malformed, mcpNotificationLog("notifications/initialized", null, true, false))
        for (k in listOf("type", "result", "error")) assertEquals(malformed, mcpNotificationLog("notifications/initialized", frameKeys = listOf("method", k)))
    }

    private fun handshakeHead(
        status: String = "HTTP/1.1 101 Switching Protocols",
        connection: String = "Upgrade",
        accept: String = "s3pPLMBiTxaQ9kYGzzhZRbK+xOo=",
        extra: String = "",
    ): String =
        "$status\r\nUpgrade: websocket\r\nConnection: $connection\r\n" +
            "Sec-WebSocket-Accept: $accept\r\n$extra\r\n"

    private companion object {
        val DIGITS_64 = "1".repeat(64)
        const val EXAMPLE_NONCE = "dGhlIHNhbXBsZSBub25jZQ=="
        const val MAX = 256 * 1024
        const val CONTINUATION = 0
        const val TEXT = 1
        const val BINARY = 2
        const val PING = 9
        const val PONG = 10
    }
}

// Top-level so the test class stays under detekt's
// LargeClass/TooManyFunctions budgets.
private fun assertClientInfoInnerShape() {
    // clientInfo's name/version were judged, but its
    // remaining Implementation members were not: a numeric
    // title/websiteUrl or malformed icons passed the
    // handshake, where the client side now rejects the
    // same shapes in serverInfo. Missing members and
    // unknown icon members stay tolerated.
    assertNull(mcpClientInfoError(null, null, null))
    assertNull(mcpClientInfoError("Agent", "https://example.invalid", true, emptyList()))
    assertNull(
        mcpClientInfoError(
            null,
            null,
            true,
            listOf(
                mapOf<String, Any?>(
                    "src" to "https://example.invalid/i.png",
                    "mimeType" to "image/png",
                    "sizes" to listOf("48x48", "any"),
                    "theme" to "dark",
                    "future" to 42,
                ),
                emptyMap(),
            ),
        ),
    )
    assertEquals(-32602 to "invalid clientInfo.title", mcpClientInfoError(42, null, null))
    assertEquals(-32602 to "invalid clientInfo.title", mcpClientInfoError(Any(), null, null))
    assertEquals(
        -32602 to "invalid clientInfo.websiteUrl",
        mcpClientInfoError(null, true, null),
    )
    val invalidIcons = -32602 to "invalid clientInfo.icons"
    assertEquals(invalidIcons, mcpClientInfoError(null, null, false))
    assertEquals(invalidIcons, mcpClientInfoError(null, null, true, listOf(null)))
    assertEquals(
        -32602 to "invalid clientInfo.icons.src",
        mcpClientInfoError(null, null, true, listOf(mapOf("src" to 42))),
    )
    assertEquals(
        -32602 to "invalid clientInfo.icons.mimeType",
        mcpClientInfoError(null, null, true, listOf(mapOf("mimeType" to Any()))),
    )
    val invalidSizes = -32602 to "invalid clientInfo.icons.sizes"
    assertEquals(invalidSizes, mcpClientInfoError(null, null, true, listOf(mapOf("sizes" to "48x48"))))
    assertEquals(
        invalidSizes,
        mcpClientInfoError(null, null, true, listOf(mapOf("sizes" to listOf("48x48", 96)))),
    )
    val invalidTheme = -32602 to "invalid clientInfo.icons.theme"
    assertEquals(invalidTheme, mcpClientInfoError(null, null, true, listOf(mapOf("theme" to "blue"))))
    assertEquals(invalidTheme, mcpClientInfoError(null, null, true, listOf(mapOf("theme" to 42))))
    mcpRequireClientInfo("Agent", null, true, listOf(mapOf("theme" to "light")))
    assertThrows(IllegalArgumentException::class.java) {
        mcpRequireClientInfo(null, null, true, listOf(mapOf("theme" to "blue")))
    }
}
