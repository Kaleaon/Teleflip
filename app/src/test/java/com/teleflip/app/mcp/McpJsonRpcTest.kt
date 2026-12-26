package com.teleflip.app.mcp

import com.teleflip.app.json.JsonValue
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.Base64

class McpJsonRpcTest {
    @Test
    fun testBuildInitializeShape() {
        val json = McpJsonRpc.buildInitialize(1)
        assertTrue(json.contains("\"method\":\"initialize\""))
        assertTrue(json.contains("\"id\":1"))
        assertTrue(json.contains("\"protocolVersion\":\"2025-03-26\""))
        assertTrue(json.contains("\"name\":\"Teleflip\""))
    }

    @Test
    fun testBuildInitializedNotificationHasNoId() {
        val json = McpJsonRpc.INITIALIZED_NOTIFICATION
        assertTrue(json.contains("\"method\":\"notifications/initialized\""))
        assertFalse(json.contains("\"id\""))
    }

    @Test
    fun testBuildToolsCallShape() {
        val json = McpJsonRpc.buildToolsCall(2, "transcribe_audio", """{"a":1}""")
        assertTrue(json.contains("\"method\":\"tools/call\""))
        assertTrue(json.contains("\"id\":2"))
        assertTrue(json.contains("\"name\":\"transcribe_audio\""))
        assertTrue(json.contains("\"arguments\":{\"a\":1}"))
    }

    @Test
    fun testBuildTranscribeArgumentsWithAndWithoutLanguage() {
        val withLanguage = McpJsonRpc.buildTranscribeArguments("QUJD", "audio/mp4", "en")
        assertTrue(withLanguage.contains("\"audio_base64\":\"QUJD\""))
        assertTrue(withLanguage.contains("\"mime_type\":\"audio/mp4\""))
        assertTrue(withLanguage.contains("\"language\":\"en\""))
        val withoutLanguage = McpJsonRpc.buildTranscribeArguments("QUJD", "audio/mp4", null)
        assertFalse(withoutLanguage.contains("language"))
    }

    @Test
    fun testBuildSpeakArgumentsEscapesText() {
        val json = McpJsonRpc.buildSpeakArguments("say \"hi\"\nnow", "en_US-joe-medium", "en")
        assertTrue(json.contains("\"text\":\"say \\\"hi\\\"\\nnow\""))
        assertTrue(json.contains("\"voice\":\"en_US-joe-medium\""))
        assertTrue(json.contains("\"language\":\"en\""))
    }

    @Test
    fun testBuildSpeakArgumentsOmitsBlankVoiceAndLanguage() {
        val json = McpJsonRpc.buildSpeakArguments("hello", null, "")
        assertTrue(json.contains("\"text\":\"hello\""))
        assertFalse(json.contains("voice"))
        assertFalse(json.contains("language"))
    }

    @Test
    fun testJsonEscape() = assertEquals("\\\"a\\\\b\\nc\\u0001d", McpJsonRpc.jsonEscape("\"a\\b\nc\u0001d"))

    @Test
    fun testExtractSseDataSkipsDoneAndNonDataLines() {
        val body = "event: message\ndata: {\"a\":1}\n\ndata: [DONE]\n\ndata: {\"b\":2}\n\n"
        assertEquals(listOf("{\"a\":1}", "{\"b\":2}"), McpJsonRpc.extractSseData(body))
        assertBomReplyFraming()
        assertSseMultiLineData()
        assertResponseIdCorrelation()
        assertInitializeResultShape()
    }

    @Test
    fun testExtractSseDataPassesPlainJsonThrough() = assertEquals(listOf("{\"id\":1}"), McpJsonRpc.extractSseData(" {\"id\":1} "))

    @Test
    fun testParseResponseSuccess() {
        val parsed = McpJsonRpc.parseResponse("""{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-03-26"}}""")
        val success = parsed as McpResponse.Success
        assertEquals(JsonValue.JsonNumber("1"), success.id)
        val result = success.result as JsonValue.JsonObject
        assertEquals(JsonValue.JsonString("2025-03-26"), result.entries["protocolVersion"])
        // A missing jsonrpc member is tolerated (plain-JSON servers),
        // but a present one must be exactly "2.0": another version, a
        // number, or null is not this protocol, on either reply shape.
        val noVersion = McpJsonRpc.parseResponse("""{"id":1,"result":{}}""")
        assertTrue(noVersion is McpResponse.Success)
        val wrongVersions =
            listOf(
                """{"jsonrpc":"1.0","id":1,"result":{}}""",
                """{"jsonrpc":"2","id":1,"result":{}}""",
                """{"jsonrpc":2.0,"id":1,"result":{}}""",
                """{"jsonrpc":null,"id":1,"result":{}}""",
                """{"jsonrpc":true,"id":1,"error":{"code":-32601,"message":"x"}}""",
            )
        for (body in wrongVersions) {
            try {
                McpJsonRpc.parseResponse(body)
                throw AssertionError("accepted non-2.0 jsonrpc reply: $body")
            } catch (expected: McpProtocolException) {
                // Present-but-not-"2.0" jsonrpc is rejected.
            }
        }
        // A string id is a legal JSON-RPC id; a boolean, object, or
        // array id is not, on either reply shape.
        val stringId = McpJsonRpc.parseResponse("""{"jsonrpc":"2.0","id":"abc","result":{}}""")
        assertEquals(JsonValue.JsonString("abc"), (stringId as McpResponse.Success).id)
        val badIds =
            listOf(
                """{"jsonrpc":"2.0","id":true,"result":{}}""",
                """{"jsonrpc":"2.0","id":{"x":1},"result":{}}""",
                """{"jsonrpc":"2.0","id":[1],"result":{}}""",
                """{"jsonrpc":"2.0","id":false,"error":{"code":-32601,"message":"x"}}""",
            )
        for (body in badIds) {
            try {
                McpJsonRpc.parseResponse(body)
                throw AssertionError("accepted non-string/number id reply: $body")
            } catch (expected: McpProtocolException) {
                // Boolean/object/array id is rejected.
            }
        }
        assertResponseStringIdBounded()
        assertResponseNumericIdWhole()
        // A request-shaped frame is not a response, even when it also
        // carries a result or an error, on either reply shape.
        val requestShaped =
            listOf(
                """{"jsonrpc":"2.0","id":1,"method":"ping","result":{}}""",
                """{"jsonrpc":"2.0","id":1,"params":{},"result":{}}""",
                """{"jsonrpc":"2.0","id":1,"method":"ping","error":{"code":-32601,"message":"x"}}""",
            )
        for (body in requestShaped) {
            try {
                McpJsonRpc.parseResponse(body)
                throw AssertionError("accepted request-shaped reply: $body")
            } catch (expected: McpProtocolException) {
                // method/params member is rejected.
            }
        }
        // Only jsonrpc/id/result/error belong in a response; any
        // other top-level member is rejected on either shape.
        val unknownMembers =
            listOf(
                """{"jsonrpc":"2.0","id":1,"result":{},"reslt":{}}""",
                """{"jsonrpc":"2.0","id":1,"type":"relay_peer","result":{}}""",
                """{"jsonrpc":"2.0","id":1,"error":{"code":-32601,"message":"x"},"extra":1}""",
            )
        for (body in unknownMembers) {
            try {
                McpJsonRpc.parseResponse(body)
                throw AssertionError("accepted unknown-member reply: $body")
            } catch (expected: McpProtocolException) {
                // Unknown top-level member is rejected.
            }
        }
    }

    @Test
    fun testParseResponseError() {
        val parsed = McpJsonRpc.parseResponse("""{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"Method not found"}}""")
        val error = parsed as McpResponse.Error
        assertEquals(-32601, error.code)
        assertEquals("Method not found", error.message)
        assertErrorDisplayTextBounded()
        // A reply carrying both result and error is malformed
        // (JSON-RPC 2.0 section 5); neither side may silently win,
        // including when one side is null.
        val both =
            listOf(
                """{"jsonrpc":"2.0","id":1,"result":{},"error":{"code":-32601,"message":"x"}}""",
                """{"jsonrpc":"2.0","id":1,"error":{"code":-32601,"message":"x"},"result":{}}""",
                """{"jsonrpc":"2.0","id":1,"result":{},"error":null}""",
                """{"jsonrpc":"2.0","id":1,"result":null,"error":{"code":-32601,"message":"x"}}""",
            )
        for (body in both) {
            try {
                McpJsonRpc.parseResponse(body)
                throw AssertionError("accepted result+error reply: $body")
            } catch (expected: McpProtocolException) {
                // Both result and error present is rejected.
            }
        }
        assertUnknownErrorMembersRejected()
    }

    @Test(expected = McpProtocolException::class)
    fun testParseResponseRejectsMissingId() {
        McpJsonRpc.parseResponse("""{"jsonrpc":"2.0","result":{}}""")
    }

    @Test(expected = McpProtocolException::class)
    fun testParseResponseRejectsNeitherResultNorError() {
        McpJsonRpc.parseResponse("""{"jsonrpc":"2.0","id":1}""")
    }

    @Test(expected = McpProtocolException::class)
    fun testParseResponseRejectsNonObjectResult() {
        McpJsonRpc.parseResponse("""{"jsonrpc":"2.0","id":1,"result":"nope"}""")
    }

    @Test(expected = McpProtocolException::class)
    fun testParseResponseRejectsMalformedJson() {
        McpJsonRpc.parseResponse("""{"jsonrpc":"2.0","id":1,"result":{""")
    }

    @Test
    fun testParseResponseStrictJsonGrammar() {
        assertStrictNumberForms()
        // Non-ASCII digits are not JSON digits: isDigit() accepted an
        // Arabic-Indic or fullwidth digit trailing an ASCII one in the
        // int, fraction, and exponent parts, so "1" + U+0662 read as a
        // number here while the speak-stream parser rejects it.
        val invalidNumbers = listOf("01", "1.", "1e", "1e+", "-.5", "1+2", "--1", "-", ".5", "1..2", "1e1.5")
        for (invalid in invalidNumbers + listOf("1\u0662", "1.\u0662", "1e\u0662", "1\uFF12", "\u0661", "-\u0661")) {
            try {
                McpJsonRpc.parseResponse("""{"jsonrpc":"2.0","id":$invalid,"result":{}}""")
                throw AssertionError("accepted malformed number: $invalid")
            } catch (expected: McpProtocolException) {
                // Strict number grammar rejects it.
            }
        }
        val duplicates =
            listOf(
                """{"jsonrpc":"2.0","id":1,"id":2,"result":{}}""",
                """{"jsonrpc":"2.0","id":1,"result":{},"result":{"x":1}}""",
                """{"jsonrpc":"2.0","id":1,"result":{"a":1,"a":2}}""",
                // Escape-decoded names collide with their plain spelling.
                """{"jsonrpc":"2.0","id":1,"\u0069d":2,"result":{}}""",
            )
        for (body in duplicates) {
            try {
                McpJsonRpc.parseResponse(body)
                throw AssertionError("accepted duplicate member: $body")
            } catch (expected: McpProtocolException) {
                // Duplicate member names are rejected, never last-wins.
            }
        }
        // Sibling objects may reuse the same member names.
        val parsed =
            McpJsonRpc.parseResponse(
                """{"jsonrpc":"2.0","id":1,"result":{"a":{"x":1},"b":{"x":2}}}""",
            )
        assertTrue(parsed is McpResponse.Success)
        // Unpaired surrogates are not characters and cannot be encoded
        // as UTF-8; a proper pair still decodes.
        val unpaired =
            listOf(
                """{"jsonrpc":"2.0","id":1,"result":{"text":"\uD800"}}""",
                """{"jsonrpc":"2.0","id":1,"result":{"text":"\uDC00"}}""",
                """{"jsonrpc":"2.0","id":1,"result":{"text":"\uD800x"}}""",
                """{"jsonrpc":"2.0","id":1,"result":{"text":"\uD800\u0041"}}""",
                """{"jsonrpc":"2.0","id":1,"result":{"\uD800":1}}""",
            )
        for (body in unpaired) {
            try {
                McpJsonRpc.parseResponse(body)
                throw AssertionError("accepted unpaired surrogate: $body")
            } catch (expected: McpProtocolException) {
                // Unpaired surrogates are rejected, never replacement text.
            }
        }
        val paired =
            McpJsonRpc.parseResponse(
                """{"jsonrpc":"2.0","id":1,"result":{"text":"\uD83D\uDE00"}}""",
            ) as McpResponse.Success
        val text =
            ((paired.result as JsonValue.JsonObject).entries["text"] as JsonValue.JsonString).value
        assertEquals("\uD83D\uDE00", text)
        // Oversized number tokens are rejected, not kept verbatim;
        // the 64-char boundary itself still parses (judged in the
        // result, since that magnitude is out of range as an id).
        val atCap = "1" + "0".repeat(63)
        val capped =
            McpJsonRpc.parseResponse("""{"jsonrpc":"2.0","id":1,"result":{"n":$atCap}}""") as McpResponse.Success
        assertEquals(JsonValue.JsonNumber(atCap), (capped.result as JsonValue.JsonObject).entries["n"])
        val oversized =
            listOf(
                "1" + "0".repeat(64),
                "0." + "1".repeat(70),
                "1e" + "9".repeat(70),
            )
        for (token in oversized) {
            try {
                McpJsonRpc.parseResponse("""{"jsonrpc":"2.0","id":1,"result":{"n":$token}}""")
                throw AssertionError("accepted oversized number token: $token")
            } catch (expected: McpProtocolException) {
                // Number tokens over the cap are rejected.
            }
        }
        // A unicode escape is exactly four hex digits; a signed form
        // ("\u+041" as 'A', "\u-001" wrapping to U+FFFF) is malformed.
        val signedEscapes =
            listOf(
                """{"jsonrpc":"2.0","id":1,"result":{"text":"\u+041"}}""",
                """{"jsonrpc":"2.0","id":1,"result":{"text":"\u-001"}}""",
                """{"jsonrpc":"2.0","id":1,"result":{"text":"\u 041"}}""",
            )
        for (body in signedEscapes) {
            try {
                McpJsonRpc.parseResponse(body)
                throw AssertionError("accepted signed unicode escape: $body")
            } catch (expected: McpProtocolException) {
                // Signed unicode escapes are rejected.
            }
        }
        val escaped =
            McpJsonRpc.parseResponse(
                """{"jsonrpc":"2.0","id":1,"result":{"text":"\u0041\u00e9"}}""",
            ) as McpResponse.Success
        val escapedText =
            ((escaped.result as JsonValue.JsonObject).entries["text"] as JsonValue.JsonString).value
        assertEquals("A\u00e9", escapedText)
    }

    @Test
    fun testParseToolsCallResultJsonText() {
        val result =
            JsonValue.JsonObject(
                mapOf(
                    "content" to
                        JsonValue.JsonArray(
                            listOf(
                                JsonValue.JsonObject(
                                    mapOf(
                                        "type" to JsonValue.JsonString("text"),
                                        "text" to JsonValue.JsonString("""{"transcript":"hello world","language":"en"}"""),
                                    ),
                                ),
                            ),
                        ),
                    "isError" to JsonValue.JsonBoolean(false),
                ),
            )
        val parsed = McpJsonRpc.parseToolsCallResult(result)
        assertEquals("hello world", parsed.transcript)
        assertEquals("en", parsed.language)
        assertFalse(parsed.isError)
        assertNull(parsed.errorText)
        assertInnerBomToolText()
    }

    @Test
    fun testParseToolsCallResultBareTextFallback() {
        val result =
            JsonValue.JsonObject(
                mapOf(
                    "content" to
                        JsonValue.JsonArray(
                            listOf(
                                JsonValue.JsonObject(
                                    mapOf(
                                        "type" to JsonValue.JsonString("text"),
                                        "text" to JsonValue.JsonString("just words"),
                                    ),
                                ),
                            ),
                        ),
                ),
            )
        val parsed = McpJsonRpc.parseToolsCallResult(result)
        assertEquals("just words", parsed.transcript)
        assertNull(parsed.language)
        assertTranscriptlessJsonObjectRejected()
        assertInnerJsonArrayRejected()
    }

    @Test
    fun testParseToolsCallResultIsError() {
        val result =
            JsonValue.JsonObject(
                mapOf(
                    "content" to
                        JsonValue.JsonArray(
                            listOf(
                                JsonValue.JsonObject(
                                    mapOf(
                                        "type" to JsonValue.JsonString("text"),
                                        "text" to JsonValue.JsonString("audio too quiet"),
                                    ),
                                ),
                            ),
                        ),
                    "isError" to JsonValue.JsonBoolean(true),
                ),
            )
        val parsed = McpJsonRpc.parseToolsCallResult(result)
        assertTrue(parsed.isError)
        assertEquals("audio too quiet", parsed.errorText)
        assertEquals("", parsed.transcript)
        assertNonBooleanIsErrorRejected()
    }

    @Test(expected = McpProtocolException::class)
    fun testParseToolsCallResultRejectsMissingContent() {
        McpJsonRpc.parseToolsCallResult(JsonValue.JsonObject(emptyMap()))
    }

    @Test(expected = McpProtocolException::class)
    fun testParseToolsCallResultRejectsNonTextBlock() {
        val result =
            JsonValue.JsonObject(
                mapOf(
                    "content" to
                        JsonValue.JsonArray(
                            listOf(
                                JsonValue.JsonObject(
                                    mapOf("type" to JsonValue.JsonString("image"), "data" to JsonValue.JsonString("x")),
                                ),
                            ),
                        ),
                ),
            )
        McpJsonRpc.parseToolsCallResult(result)
    }

    @Test
    fun testParseSpeakResultHappyPath() {
        val result = speakResult("""{"audio_base64":"UklGRg==","mime_type":"audio/wav","duration_seconds":1.5}""", isError = false)
        val parsed = McpJsonRpc.parseSpeakResult(result)
        assertFalse(parsed.isError)
        assertNull(parsed.errorText)
        assertEquals("audio/wav", parsed.mimeType)
        assertEquals(1.5, parsed.durationSeconds!!, 0.001)
        assertEquals(listOf<Byte>(0x52, 0x49, 0x46, 0x46), parsed.audioBytes.toList())
        assertUnshowableDurationsDropped()
    }

    @Test
    fun testParseSpeakResultIsError() {
        val result = speakResult("synthesis failed", isError = true)
        val parsed = McpJsonRpc.parseSpeakResult(result)
        assertTrue(parsed.isError)
        assertEquals("synthesis failed", parsed.errorText)
        assertEquals(0, parsed.audioBytes.size)
    }

    @Test(expected = McpProtocolException::class)
    fun testParseSpeakResultRejectsInvalidBase64() {
        val result = speakResult("""{"audio_base64":"!!!not-base64!!!","mime_type":"audio/wav"}""", isError = false)
        McpJsonRpc.parseSpeakResult(result)
    }

    @Test
    fun testParseSpeakResultRejectsMissingAudio() {
        // An empty audio_base64 is no audio either: it decoded
        // to zero bytes and read as a successful silent reply,
        // where a missing member already threw.
        val badCases =
            listOf(
                """{"mime_type":"audio/wav","duration_seconds":1.5}""",
                """{"audio_base64":"","mime_type":"audio/wav"}""",
                """{"audio_base64":""}""",
            )
        for (bad in badCases) {
            try {
                McpJsonRpc.parseSpeakResult(speakResult(bad, isError = false))
                throw AssertionError("accepted speech result with no audio: $bad")
            } catch (expected: McpProtocolException) {
                // expected
            }
        }
    }

    @Test(expected = McpProtocolException::class)
    fun testParseSpeakResultRejectsNonJsonText() {
        val result = speakResult("not json at all", isError = false)
        McpJsonRpc.parseSpeakResult(result)
    }

    @Test
    fun testBuildDescribeArgumentsShape() {
        val arguments = buildDescribeArguments("aGVsbG8=", "image/jpeg")
        assertEquals("""{"image_base64":"aGVsbG8=","mime_type":"image/jpeg"}""", arguments)
    }

    @Test
    fun testParseDescribeResultHappyPath() {
        val result = speakResult("""{"description":"a red house under a yellow sun"}""", isError = false)
        val parsed = parseDescribeResult(result)
        assertFalse(parsed.isError)
        assertNull(parsed.errorText)
        assertEquals("a red house under a yellow sun", parsed.description)
    }

    @Test
    fun testParseDescribeResultIsError() {
        val result = speakResult("image description is not set up on this server yet", isError = true)
        val parsed = parseDescribeResult(result)
        assertTrue(parsed.isError)
        assertEquals("image description is not set up on this server yet", parsed.errorText)
        assertEquals("", parsed.description)
    }

    @Test
    fun testParseDescribeResultBareTextFallback() {
        val result = speakResult("a red house under a yellow sun", isError = false)
        val parsed = parseDescribeResult(result)
        assertFalse(parsed.isError)
        assertEquals("a red house under a yellow sun", parsed.description)
    }

    @Test(expected = McpProtocolException::class)
    fun testParseDescribeResultRejectsMissingDescription() {
        val result = speakResult("""{"something_else":"x"}""", isError = false)
        parseDescribeResult(result)
    }

    @Test(expected = McpProtocolException::class)
    fun testParseDescribeResultRejectsBlankDescription() {
        val result = speakResult("""{"description":"   "}""", isError = false)
        parseDescribeResult(result)
    }

    @Test(expected = McpProtocolException::class)
    fun testParseDescribeResultRejectsBlankBareText() {
        val result = speakResult("   ", isError = false)
        parseDescribeResult(result)
    }

    @Test
    fun testParseSpeakStreamResponsePlainJsonSizesAndEscapedSlash() {
        // Size 0 is not here: an empty audio_base64 is no
        // audio and fails as a protocol error (bad cases below).
        val sizes = listOf(1, 2, 3, 4, 15, 16 * 1024 + 5)
        for (size in sizes) {
            val raw = ByteArray(size) { (it * 29 + 3).toByte() }
            val b64 = Base64.getEncoder().encodeToString(raw).replace("/", "\\/")
            val innerText = McpJsonRpc.jsonEscape("""{"mime_type":"audio/wav","audio_base64":"$b64","duration_seconds":2.75}""")
            val body = """{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","text":"$innerText"}],"isError":false}}"""
            val out = ByteArrayOutputStream()
            val response = parseSpeakStreamResponse(ByteArrayInputStream(body.toByteArray(Charsets.UTF_8)), out)
            assertEquals(SpeakStreamResponse.Audio("audio/wav", 2.75), response)
            assertArrayEquals("Mismatch for size=$size", raw, out.toByteArray())
        }
    }

    @Test
    fun testParseSpeakStreamResponseSseFraming() {
        val raw = byteArrayOf(0x52, 0x49, 0x46, 0x46, 0x10, 0x20)
        val b64 = Base64.getEncoder().encodeToString(raw)
        val innerText = McpJsonRpc.jsonEscape("""{"audio_base64":"$b64","mime_type":"audio/wav","duration_seconds":0.5}""")
        val sse =
            ": keepalive\r\n" +
                "event: message\r\n" +
                "data: {\"jsonrpc\":\"2.0\",\"method\":\"notifications/progress\"}\r\n" +
                "data: [DONE]\r\n" +
                "data: {\"jsonrpc\":\"2.0\",\"id\":2,\"result\":{\"content\":[{\"type\":\"text\",\"text\":\"$innerText\"}]}}\r\n\r\n"
        val out = ByteArrayOutputStream()
        val response = parseSpeakStreamResponse(ByteArrayInputStream(sse.toByteArray(Charsets.UTF_8)), out)
        assertEquals(SpeakStreamResponse.Audio("audio/wav", 0.5), response)
        assertArrayEquals(raw, out.toByteArray())
        assertBomSpeakStreamFraming(sse, raw)
    }

    @Test
    fun testParseSpeakStreamResponseIsErrorBeforeAndAfterContent() {
        val beforeBody =
            """{"jsonrpc":"2.0","id":2,"result":{"isError":true,"content":[{"type":"text","text":"voice \"joe\" not found"}]}}"""
        val afterBody =
            """{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","text":"synthesis failed\nretry"}],"isError":true}}"""

        val outBefore = ByteArrayOutputStream()
        val respBefore = parseSpeakStreamResponse(ByteArrayInputStream(beforeBody.toByteArray(Charsets.UTF_8)), outBefore)
        assertEquals(SpeakStreamResponse.ToolError("voice \"joe\" not found"), respBefore)
        assertEquals(0, outBefore.size())

        val outAfter = ByteArrayOutputStream()
        val respAfter = parseSpeakStreamResponse(ByteArrayInputStream(afterBody.toByteArray(Charsets.UTF_8)), outAfter)
        assertEquals(SpeakStreamResponse.ToolError("synthesis failed\nretry"), respAfter)
        assertEquals(0, outAfter.size())
        assertUnconfirmedTextBlockNotStreamed()
    }

    @Test
    fun testParseSpeakStreamResponseInvalidBase64AndProtocolErrors() {
        val badCases =
            listOf(
                """{"audio_base64":"!!!not-base64!!!"}""",
                """{"audio_base64":"A"}""",
                """{"audio_base64":"AA="}""",
                """{"audio_base64":"UklGRg==A"}""",
                """{"mime_type":"audio/wav"}""",
                // An empty audio_base64 streamed zero bytes and
                // still read as Audio, where a missing member
                // already failed as no audio.
                """{"audio_base64":""}""",
                """{"audio_base64":"","mime_type":"audio/wav"}""",
                // A repeated member inside the speech result is
                // not a result: a second audio_base64 appended
                // its audio again, a non-string one was papered
                // over by a later valid one, and a repeated
                // mime_type/duration_seconds kept the last.
                """{"audio_base64":"UklGRg==","audio_base64":"UklGRg=="}""",
                """{"audio_base64":7,"audio_base64":"UklGRg=="}""",
                """{"mime_type":7,"mime_type":"audio/wav","audio_base64":"UklGRg=="}""",
                """{"duration_seconds":"1.5","duration_seconds":1.5,"audio_base64":"UklGRg=="}""",
                """{"language":"en","language":"fr","audio_base64":"UklGRg=="}""",
                // A repeated member inside a skipped nested
                // value is not well-formed either: skipped
                // objects discarded their keys unread.
                """{"meta":{"a":1,"a":2},"audio_base64":"UklGRg=="}""",
                """{"meta":[{"a":1,"a":2}],"audio_base64":"UklGRg=="}""",
                """{"mime_type":{"a":1,"a":2},"audio_base64":"UklGRg=="}""",
                // A malformed number is not a number: the
                // streaming reader accepted any run of digits
                // and ".eE+-", so these read as a duration (or
                // were skipped) instead of failing.
                """{"duration_seconds":01,"audio_base64":"UklGRg=="}""",
                """{"duration_seconds":1.,"audio_base64":"UklGRg=="}""",
                """{"duration_seconds":1e,"audio_base64":"UklGRg=="}""",
                """{"duration_seconds":1e+,"audio_base64":"UklGRg=="}""",
                """{"duration_seconds":-,"audio_base64":"UklGRg=="}""",
                """{"duration_seconds":1-2,"audio_base64":"UklGRg=="}""",
                """{"meta":01,"audio_base64":"UklGRg=="}""",
                """{"meta":[1e],"audio_base64":"UklGRg=="}""",
                """{"duration_seconds":${"1".repeat(65)},"audio_base64":"UklGRg=="}""",
                "not json at all",
            ) + speakBadInnerStringCases()
        for (inner in badCases) {
            val escaped = McpJsonRpc.jsonEscape(inner)
            val body = """{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","text":"$escaped"}],"isError":false}}"""
            val response = parseSpeakStreamResponse(ByteArrayInputStream(body.toByteArray(Charsets.UTF_8)), ByteArrayOutputStream())
            assertTrue("Expected ProtocolError for $inner, got $response", response is SpeakStreamResponse.ProtocolError)
        }
    }

    @Test
    fun testParseSpeakStreamResponseRpcErrorEmptyAndUnreadable() {
        val rpcErrBody = """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"Method not found"}}"""
        assertEquals(
            SpeakStreamResponse.RpcError(-32601, "Method not found"),
            parseSpeakStreamResponse(ByteArrayInputStream(rpcErrBody.toByteArray(Charsets.UTF_8)), ByteArrayOutputStream()),
        )
        assertEquals(
            SpeakStreamResponse.EmptyReply,
            parseSpeakStreamResponse(ByteArrayInputStream("   \n\t ".toByteArray(Charsets.UTF_8)), ByteArrayOutputStream()),
        )
        assertEquals(
            SpeakStreamResponse.UnreadableReply,
            parseSpeakStreamResponse(ByteArrayInputStream("not json or sse".toByteArray(Charsets.UTF_8)), ByteArrayOutputStream()),
        )
        // Not this protocol's response, unreadable both shapes:
        // jsonrpc not "2.0" (739), id not string/number (740),
        // unknown top-level member (742) — envelope skipped all
        // three unread, request-shaped frame read as the answer.
        val badEnvelopeBodies = speakBadEnvelopeBodies()
        for (body in badEnvelopeBodies) {
            val out = ByteArrayOutputStream()
            assertEquals(
                SpeakStreamResponse.UnreadableReply,
                parseSpeakStreamResponse(ByteArrayInputStream(body.toByteArray(Charsets.UTF_8)), out),
            )
            assertEquals(0, out.size())
        }
        // A string id stays valid.
        assertEquals(
            SpeakStreamResponse.RpcError(-32601, "Method not found"),
            parseSpeakStreamResponse(
                ByteArrayInputStream(
                    """{"jsonrpc":"2.0","id":"2","error":{"code":-32601,"message":"Method not found"}}"""
                        .toByteArray(Charsets.UTF_8),
                ),
                ByteArrayOutputStream(),
            ),
        )
        // A missing jsonrpc member stays tolerated.
        assertEquals(
            SpeakStreamResponse.RpcError(-32601, "Method not found"),
            parseSpeakStreamResponse(
                ByteArrayInputStream(
                    """{"id":2,"error":{"code":-32601,"message":"Method not found"}}""".toByteArray(Charsets.UTF_8),
                ),
                ByteArrayOutputStream(),
            ),
        )
        assertSpeakBoundaryIdAccepted()
        assertSpeakPairedSurrogateAccepted()
        assertSpeakLongMemberNamesAndMime()
        assertSpeakErrorTruncationSurrogateBoundary()
        // Sibling objects inside a skipped value may reuse a
        // member name; only repeats within one object fail.
        assertEquals(
            SpeakStreamResponse.RpcError(-32601, "Method not found"),
            parseSpeakStreamResponse(
                ByteArrayInputStream(
                    """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"Method not found","data":{"a":{"x":1},"b":{"x":2}}}}"""
                        .toByteArray(Charsets.UTF_8),
                ),
                ByteArrayOutputStream(),
            ),
        )
        // An SSE frame that is not this protocol's response (bad
        // id, bad version, unknown member, both error+result, or
        // a repeated id) is skipped for the next data frame,
        // streaming nothing; the error data member stays tolerated.
        val sseBadFirstFrames = speakBadSseFirstFrames()
        val sseGoodFrame =
            "data: {\"jsonrpc\":\"2.0\",\"id\":2,\"error\":" +
                "{\"code\":-32601,\"message\":\"Method not found\",\"data\":{}}}\r\n\r\n"
        for (badFrame in sseBadFirstFrames) {
            val out = ByteArrayOutputStream()
            val body = "data: $badFrame\r\n" + sseGoodFrame
            assertEquals(
                SpeakStreamResponse.RpcError(-32601, "Method not found"),
                parseSpeakStreamResponse(ByteArrayInputStream(body.toByteArray(Charsets.UTF_8)), out),
            )
            assertEquals(0, out.size())
        }
    }
}

// Top-level for detekt LargeClass headroom (slice 770).
private fun speakResult(
    text: String,
    isError: Boolean,
): JsonValue.JsonObject =
    JsonValue.JsonObject(
        mapOf(
            "content" to
                JsonValue.JsonArray(
                    listOf(
                        JsonValue.JsonObject(
                            mapOf(
                                "type" to JsonValue.JsonString("text"),
                                "text" to JsonValue.JsonString(text),
                            ),
                        ),
                    ),
                ),
            "isError" to JsonValue.JsonBoolean(isError),
        ),
    )

private fun speakBadEnvelopeBodies(): List<String> {
    val bodies =
        listOf(
            """{"jsonrpc":"1.0","id":2,"result":{"content":[{"type":"text","text":"x"}]}}""",
            """{"jsonrpc":2.0,"id":2,"error":{"code":-32601,"message":"x"}}""",
            """{"jsonrpc":null,"id":2,"error":{"code":-32601,"message":"x"}}""",
            """{"jsonrpc":true,"id":2,"error":{"code":-32601,"message":"x"}}""",
            """{"jsonrpc":"2.0","id":true,"result":{"content":[{"type":"text","text":"x"}]}}""",
            """{"jsonrpc":"2.0","id":{},"error":{"code":-32601,"message":"x"}}""",
            """{"jsonrpc":"2.0","id":[2],"error":{"code":-32601,"message":"x"}}""",
            """{"jsonrpc":"2.0","id":null,"error":{"code":-32601,"message":"x"}}""",
            """{"jsonrpc":"2.0","id":2,"method":"tools/call","result":{"content":[]}}""",
            """{"jsonrpc":"2.0","id":2,"params":{},"error":{"code":-32601,"message":"x"}}""",
            """{"jsonrpc":"2.0","id":2,"type":"relay_peer","error":{"code":-32601,"message":"x"}}""",
            // Both result and error (either order), or either
            // repeated, is not a response: envelope read both as
            // the RPC error, repeated result streamed twice.
            """{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","text":"x"}]},"error":{"code":-32601,"message":"x"}}""",
            """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"x"},"result":{"content":[]}}""",
            """{"jsonrpc":"2.0","id":2,"result":{"content":[]},"result":{"content":[]}}""",
            """{"jsonrpc":"2.0","id":2,"error":{"code":-1,"message":"x"},"error":{"code":-32601,"message":"y"}}""",
            // A repeated jsonrpc or id member is not a
            // response: a doubled "2.0" passed, and a null id
            // beside a valid one read as answering this request.
            """{"jsonrpc":"2.0","jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"x"}}""",
            """{"jsonrpc":"2.0","id":null,"id":2,"error":{"code":-32601,"message":"x"}}""",
            """{"jsonrpc":"2.0","id":2,"id":null,"result":{"content":[{"type":"text","text":"x"}]}}""",
            """{"jsonrpc":"2.0","id":2,"id":3,"error":{"code":-32601,"message":"x"}}""",
            // A repeated member inside the error object is
            // not an error: the last occurrence won, so a
            // fractional code or non-string message followed
            // by a valid one read as a clean RPC error.
            """{"jsonrpc":"2.0","id":2,"error":{"code":-1,"code":-32601,"message":"x"}}""",
            """{"jsonrpc":"2.0","id":2,"error":{"code":1.5,"code":-32601,"message":"x"}}""",
            """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":7,"message":"x"}}""",
            """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"x","data":1,"data":2}}""",
            // Repeated result-object member: isError true-then-false
            // read error text as speech; repeated content re-streamed.
            """{"jsonrpc":"2.0","id":2,"result":{"isError":true,"content":[{"type":"text","text":"x"}],"isError":false}}""",
            """{"jsonrpc":"2.0","id":2,"result":{"isError":"true","isError":true,"content":[{"type":"text","text":"x"}]}}""",
            """{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","text":"x"}],"content":[{"type":"text","text":"x"}]}}""",
            """{"jsonrpc":"2.0","id":2,"result":{"structuredContent":1,"structuredContent":2,"content":[{"type":"text","text":"x"}]}}""",
            // Repeated content-block member: a second type
            // reclassified the block, repeated text re-streamed.
            """{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"image","type":"text","text":"x"}]}}""",
            """{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":7,"type":"text","text":"x"}]}}""",
            """{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","text":"x","text":"x"}]}}""",
            """{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","annotations":1,"annotations":2,"text":"x"}]}}""",
            // A repeated member inside a skipped nested value
            // (error data, unknown result member, a non-text
            // block's annotations, an extra block after the
            // text block) passed silently: skipped objects
            // discarded their keys unread.
            """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"x","data":{"a":1,"a":2}}}""",
            """{"jsonrpc":"2.0","id":2,"result":{"structuredContent":{"a":1,"a":2},"content":[{"type":"text","text":"x"}]}}""",
            """{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"image","annotations":{"a":1,"a":2}},{"type":"text","text":"x"}]}}""",
            """{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","text":"x"},{"type":"image","type":"image"}]}}""",
            // A malformed number anywhere in the envelope
            // (id, error code, skipped error data) is not a
            // response: the streaming reader accepted any run
            // of digits and ".eE+-", so "01" read as code 1
            // and an oversized token was buffered whole.
            """{"jsonrpc":"2.0","id":01,"error":{"code":-32601,"message":"x"}}""",
            """{"jsonrpc":"2.0","id":1e,"error":{"code":-32601,"message":"x"}}""",
            """{"jsonrpc":"2.0","id":2,"error":{"code":01,"message":"x"}}""",
            """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"x","data":1.}}""",
            """{"jsonrpc":"2.0","id":${"1".repeat(65)},"error":{"code":-32601,"message":"x"}}""",
            // A numeric id that is not a whole number in Int
            // range cannot echo an id this client sent: the
            // envelope skipped any number unread, so a
            // fractional, exponent-form, non-finite, or
            // out-of-range id streamed audio (or read as an
            // RPC error) where parseResponse rejects it
            // (slice 764).
            """{"jsonrpc":"2.0","id":1.5,"result":{"content":[{"type":"text","text":"x"}]}}""",
            """{"jsonrpc":"2.0","id":1.0,"error":{"code":-32601,"message":"x"}}""",
            """{"jsonrpc":"2.0","id":1e2,"error":{"code":-32601,"message":"x"}}""",
            """{"jsonrpc":"2.0","id":1e999,"error":{"code":-32601,"message":"x"}}""",
            """{"jsonrpc":"2.0","id":2147483648,"error":{"code":-32601,"message":"x"}}""",
            """{"jsonrpc":"2.0","id":-2147483649,"error":{"code":-32601,"message":"x"}}""",
            """{"jsonrpc":"2.0","id":${"1".repeat(64)},"error":{"code":-32601,"message":"x"}}""",
            // A string id past the 128-char cap cannot echo an
            // id this client sent: the envelope skipped any
            // string unread, so an overlong id streamed audio
            // (or read as an RPC error) where parseResponse
            // rejects it (slice 763).
            """{"jsonrpc":"2.0","id":"${"i".repeat(129)}","result":{"content":[{"type":"text","text":"x"}]}}""",
            """{"jsonrpc":"2.0","id":"${"i".repeat(129)}","error":{"code":-32601,"message":"x"}}""",
            // An unpaired surrogate anywhere in the envelope
            // (message, id, key, skipped data, result text), or
            // a non-ASCII-hex unicode escape, is not a
            // response: the streaming unescape passed lone
            // surrogates through and Character.digit decoded
            // fullwidth/Arabic-Indic escape digits.
            """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"\uD800"}}""",
            """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"\uDC00"}}""",
            """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"\uD800x"}}""",
            """{"jsonrpc":"2.0","id":"\uD800","error":{"code":-32601,"message":"x"}}""",
            """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"x","data":"\uD800"}}""",
            """{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","text":"\uD800"}]}}""",
            """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"\u+041"}}""",
            """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"\uＡ041"}}""",
            """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"\u٠41"}}""",
            // An unknown member inside the error object is
            // not an error: only code/message/data belong
            // there (JSON-RPC 2.0 section 5.1), but the
            // envelope skipped any other member unread and
            // read the frame as a clean RPC error where
            // parseResponse rejects it.
            """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"x","extra":1}}""",
            """{"jsonrpc":"2.0","id":2,"error":{"extra":1,"code":-32601,"message":"x"}}""",
            """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"x","mesage":"y"}}""",
            // A present isError that is not a boolean is not a
            // result: it was skipped and defaulted to false, so
            // a tool error flagged "true"/1/null read its error
            // text as speech (or a transcript) instead.
            """{"jsonrpc":"2.0","id":2,"result":{"isError":"true","content":[{"type":"text","text":"x"}]}}""",
            """{"jsonrpc":"2.0","id":2,"result":{"isError":1,"content":[{"type":"text","text":"x"}]}}""",
            """{"jsonrpc":"2.0","id":2,"result":{"isError":null,"content":[{"type":"text","text":"x"}]}}""",
            """{"jsonrpc":"2.0","id":2,"result":{"isError":{},"content":[{"type":"text","text":"x"}]}}""",
            """{"jsonrpc":"2.0","id":2,"result":{"isError":[],"content":[{"type":"text","text":"x"}]}}""",
        )
    return bodies
}

private fun assertSpeakBoundaryIdAccepted() {
    // Int-range boundary ids and an at-cap (128-char) string
    // id stay valid; one past either is unreadable (bad bodies).
    for (id in listOf("2147483647", "-2147483648", "\"" + "i".repeat(128) + "\"")) {
        assertEquals(
            SpeakStreamResponse.RpcError(-32601, "Method not found"),
            parseSpeakStreamResponse(
                ByteArrayInputStream(
                    """{"jsonrpc":"2.0","id":$id,"error":{"code":-32601,"message":"Method not found"}}"""
                        .toByteArray(Charsets.UTF_8),
                ),
                ByteArrayOutputStream(),
            ),
        )
    }
}

private fun assertSpeakPairedSurrogateAccepted() {
    // A proper surrogate pair and plain ASCII-hex escapes
    // still decode in a streamed string.
    assertEquals(
        SpeakStreamResponse.RpcError(-32601, "A\u00e9 \uD83D\uDE00"),
        parseSpeakStreamResponse(
            ByteArrayInputStream(
                """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"\u0041\u00e9 \uD83D\uDE00"}}"""
                    .toByteArray(Charsets.UTF_8),
            ),
            ByteArrayOutputStream(),
        ),
    )
}

private fun speakBadInnerStringCases(): List<String> =
    // An unpaired surrogate is not a character, and a unicode
    // escape is four ASCII hex digits: the streaming unescape
    // passed lone surrogates into the mime type and
    // Character.digit decoded signed/fullwidth/Arabic-Indic
    // escape digits.
    listOf(
        """{"mime_type":"\uD800","audio_base64":"UklGRg=="}""",
        """{"mime_type":"\uDC00","audio_base64":"UklGRg=="}""",
        """{"mime_type":"\uD800x","audio_base64":"UklGRg=="}""",
        """{"\uD800":1,"audio_base64":"UklGRg=="}""",
        """{"meta":"\uD800","audio_base64":"UklGRg=="}""",
        """{"mime_type":"\u+041","audio_base64":"UklGRg=="}""",
        """{"mime_type":"\uＡ041","audio_base64":"UklGRg=="}""",
        """{"mime_type":"\u٠41","audio_base64":"UklGRg=="}""",
    )

private fun speakBadSseFirstFrames(): List<String> =
    listOf(
        "{\"jsonrpc\":\"2.0\",\"id\":true,\"error\":{\"code\":-1,\"message\":\"old\"}}",
        "{\"jsonrpc\":\"1.0\",\"id\":2,\"error\":{\"code\":-1,\"message\":\"old\"}}",
        "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"ping\",\"error\":{\"code\":-1,\"message\":\"old\"}}",
        "{\"jsonrpc\":\"2.0\",\"id\":2,\"error\":{\"code\":-1,\"message\":\"old\"},\"result\":{\"content\":[]}}",
        "{\"jsonrpc\":\"2.0\",\"id\":null,\"id\":2,\"error\":{\"code\":-1,\"message\":\"old\"}}",
        "{\"jsonrpc\":\"2.0\",\"id\":2,\"error\":{\"code\":1.5,\"code\":-1,\"message\":\"old\"}}",
        "{\"jsonrpc\":\"2.0\",\"id\":2,\"result\":{\"isError\":true,\"isError\":false,\"content\":[]}}",
        "{\"jsonrpc\":\"2.0\",\"id\":2,\"result\":{\"content\":[{\"type\":\"image\",\"type\":\"text\",\"text\":\"x\"}]}}",
        "{\"jsonrpc\":\"2.0\",\"id\":2,\"error\":{\"code\":-1,\"message\":\"old\",\"data\":{\"a\":1,\"a\":2}}}",
        "{\"jsonrpc\":\"2.0\",\"id\":01,\"error\":{\"code\":-1,\"message\":\"old\"}}",
        "{\"jsonrpc\":\"2.0\",\"id\":1.5,\"error\":{\"code\":-1,\"message\":\"old\"}}",
        "{\"jsonrpc\":\"2.0\",\"id\":\"" + "i".repeat(129) + "\",\"error\":{\"code\":-1,\"message\":\"old\"}}",
        "{\"jsonrpc\":\"2.0\",\"id\":2,\"error\":{\"code\":-1,\"message\":\"\\uD800\"}}",
        "{\"jsonrpc\":\"2.0\",\"id\":2,\"error\":{\"code\":-1,\"message\":\"old\",\"extra\":1}}",
        "{\"jsonrpc\":\"2.0\",\"id\":2,\"result\":{\"isError\":\"true\",\"content\":[]}}",
    )

// A mime_type past the streaming parser's small-string cap reads
// as absent there; the plain parser returned it whole, so the same
// reply judged differently by shape and a server could hand the
// player a megabyte-long "type". At-cap kept, audio unaffected.
// Top-level for detekt LargeClass headroom.
private fun assertPlainSpeakMimeBounded() {
    assertBlankSpeakMimeAbsent()
    for ((mime, expected) in listOf("m".repeat(1024) to "m".repeat(1024), "m".repeat(1025) to null)) {
        val inner = """{"audio_base64":"UklGRg==","mime_type":"$mime"}"""
        val block = JsonValue.JsonObject(mapOf("type" to JsonValue.JsonString("text"), "text" to JsonValue.JsonString(inner)))
        val result = JsonValue.JsonObject(mapOf("content" to JsonValue.JsonArray(listOf(block))))
        val parsed = McpJsonRpc.parseSpeakResult(result)
        assertEquals(expected, parsed.mimeType)
        assertEquals(4, parsed.audioBytes.size)
    }
}

// A blank mime_type is no type at all: both speak parsers kept
// "" / whitespace as the type handed to the player, where a
// blank language already reads as absent (slice 761) and a
// non-string mime_type reads as absent. Blank now reads as
// absent in both shapes; audio unaffected. Top-level for
// detekt LargeClass headroom.
private fun assertBlankSpeakMimeAbsent() {
    for (mime in listOf("", "  ")) {
        val inner = """{"audio_base64":"UklGRg==","mime_type":"$mime"}"""
        val block = JsonValue.JsonObject(mapOf("type" to JsonValue.JsonString("text"), "text" to JsonValue.JsonString(inner)))
        val result = JsonValue.JsonObject(mapOf("content" to JsonValue.JsonArray(listOf(block))))
        val parsed = McpJsonRpc.parseSpeakResult(result)
        assertNull("blank mime_type", parsed.mimeType)
        assertEquals(4, parsed.audioBytes.size)
        val body = """{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","text":"${McpJsonRpc.jsonEscape(inner)}"}]}}"""
        val out = ByteArrayOutputStream()
        assertEquals(
            SpeakStreamResponse.Audio(null, null),
            parseSpeakStreamResponse(ByteArrayInputStream(body.toByteArray(Charsets.UTF_8)), out),
        )
        assertEquals(4, out.size())
    }
}

// A duration no clock can show (overflow to Infinity, or negative)
// is dropped like a non-number one in both speak parsers; the audio
// itself stays. Top-level for detekt LargeClass headroom.
private fun assertUnshowableDurationsDropped() {
    assertPlainSpeakMimeBounded()
    for (bad in listOf("1e999", "-1e999", "-2.5")) {
        val inner = """{"audio_base64":"UklGRg==","duration_seconds":$bad}"""
        val block = JsonValue.JsonObject(mapOf("type" to JsonValue.JsonString("text"), "text" to JsonValue.JsonString(inner)))
        val result = JsonValue.JsonObject(mapOf("content" to JsonValue.JsonArray(listOf(block))))
        val parsed = McpJsonRpc.parseSpeakResult(result)
        assertNull("duration $bad", parsed.durationSeconds)
        assertEquals(4, parsed.audioBytes.size)
        val body = """{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","text":"${McpJsonRpc.jsonEscape(inner)}"}]}}"""
        val out = ByteArrayOutputStream()
        val response = parseSpeakStreamResponse(ByteArrayInputStream(body.toByteArray(Charsets.UTF_8)), out)
        assertEquals("duration $bad", SpeakStreamResponse.Audio(null, null), response)
        assertEquals(4, out.size())
    }
}

// Member names are judged whole, not by their first 1024 chars:
// distinct long unknown names sharing that prefix are not repeats,
// an exact long repeat still is, and a mime_type past the cap
// reads as absent instead of a truncated type. Top-level for
// detekt LargeClass headroom.
private fun assertSpeakLongMemberNamesAndMime() {
    val prefix = "x".repeat(1024)
    val distinct =
        """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"Method not found",""" +
            """"data":{"${prefix}a":1,"${prefix}b":2}}}"""
    assertEquals(
        SpeakStreamResponse.RpcError(-32601, "Method not found"),
        parseSpeakStreamResponse(ByteArrayInputStream(distinct.toByteArray(Charsets.UTF_8)), ByteArrayOutputStream()),
    )
    val repeated =
        """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"Method not found",""" +
            """"data":{"${prefix}a":1,"${prefix}a":2}}}"""
    assertEquals(
        SpeakStreamResponse.UnreadableReply,
        parseSpeakStreamResponse(ByteArrayInputStream(repeated.toByteArray(Charsets.UTF_8)), ByteArrayOutputStream()),
    )
    val innerDistinct = """{"${prefix}a":1,"${prefix}b":2,"audio_base64":"UklGRg=="}"""
    val distinctBody =
        """{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","text":"${McpJsonRpc.jsonEscape(innerDistinct)}"}]}}"""
    val distinctOut = ByteArrayOutputStream()
    assertEquals(
        SpeakStreamResponse.Audio(null, null),
        parseSpeakStreamResponse(ByteArrayInputStream(distinctBody.toByteArray(Charsets.UTF_8)), distinctOut),
    )
    assertEquals(4, distinctOut.size())
    for ((mime, expected) in listOf("m".repeat(1024) to "m".repeat(1024), "m".repeat(1025) to null)) {
        val inner = """{"audio_base64":"UklGRg==","mime_type":"$mime"}"""
        val body =
            """{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","text":"${McpJsonRpc.jsonEscape(inner)}"}]}}"""
        val out = ByteArrayOutputStream()
        assertEquals(
            SpeakStreamResponse.Audio(expected, null),
            parseSpeakStreamResponse(ByteArrayInputStream(body.toByteArray(Charsets.UTF_8)), out),
        )
        assertEquals(4, out.size())
    }
}

// Error text bound for display is capped like the streaming
// parser caps it (RPC message 1024 chars, tool error text
// 4096): the plain parser returned the whole string, so a
// server could put megabytes of error into the failure
// dialog. Non-error text is not capped. Top-level for detekt
// LargeClass headroom.
private fun assertErrorDisplayTextBounded() {
    assertLanguageMetadataBounded()
    val longMessage = "x".repeat(5000)
    val rpcBody = """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"$longMessage"}}"""
    val rpcError = McpJsonRpc.parseResponse(rpcBody) as McpResponse.Error
    assertEquals("x".repeat(1024), rpcError.message)
    val atCap = "x".repeat(1024)
    val atCapBody = """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"$atCap"}}"""
    assertEquals(atCap, (McpJsonRpc.parseResponse(atCapBody) as McpResponse.Error).message)
    // Truncation never leaves a lone high surrogate behind.
    val splitPair = "x".repeat(1023) + "\uD83D\uDE00" + "y".repeat(100)
    val splitBody =
        """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"${McpJsonRpc.jsonEscape(splitPair)}"}}"""
    assertEquals("x".repeat(1023), (McpJsonRpc.parseResponse(splitBody) as McpResponse.Error).message)
    val longError = "e".repeat(5000)
    val block = JsonValue.JsonObject(mapOf("type" to JsonValue.JsonString("text"), "text" to JsonValue.JsonString(longError)))
    val result =
        JsonValue.JsonObject(
            mapOf("content" to JsonValue.JsonArray(listOf(block)), "isError" to JsonValue.JsonBoolean(true)),
        )
    val capped = "e".repeat(4096)
    assertEquals(capped, McpJsonRpc.parseToolsCallResult(result).errorText)
    assertEquals(capped, McpJsonRpc.parseSpeakResult(result).errorText)
    assertEquals(capped, parseDescribeResult(result).errorText)
    assertEquals(capped, parseTranslateResult(result).errorText)
    assertEquals(capped, parseSummarizeResult(result).errorText)
    val okBlock =
        JsonValue.JsonObject(mapOf("type" to JsonValue.JsonString("text"), "text" to JsonValue.JsonString(longError)))
    val okResult = JsonValue.JsonObject(mapOf("content" to JsonValue.JsonArray(listOf(okBlock))))
    assertEquals(longError, McpJsonRpc.parseToolsCallResult(okResult).transcript)
}

// Streamed error truncation never leaves a lone high
// surrogate behind, mirroring boundedErrorDisplay (slice
// 758): the small-string cap (RPC message, 1024) and the
// prefix capture (tool error text, 4096) both kept the high
// half of a pair straddling the cap, which displays as
// replacement text. A pair ending exactly at the cap is
// kept whole. Top-level for detekt LargeClass headroom.
private fun assertSpeakErrorTruncationSurrogateBoundary() {
    val splitMessage = "x".repeat(1023) + "\uD83D\uDE00" + "y".repeat(100)
    val splitBody =
        """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"${McpJsonRpc.jsonEscape(splitMessage)}"}}"""
    assertEquals(
        SpeakStreamResponse.RpcError(-32601, "x".repeat(1023)),
        parseSpeakStreamResponse(ByteArrayInputStream(splitBody.toByteArray(Charsets.UTF_8)), ByteArrayOutputStream()),
    )
    val atCapMessage = "x".repeat(1022) + "\uD83D\uDE00"
    val atCapBody =
        """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"${McpJsonRpc.jsonEscape(atCapMessage)}"}}"""
    assertEquals(
        SpeakStreamResponse.RpcError(-32601, atCapMessage),
        parseSpeakStreamResponse(ByteArrayInputStream(atCapBody.toByteArray(Charsets.UTF_8)), ByteArrayOutputStream()),
    )
    val splitError = "e".repeat(4095) + "\uD83D\uDE00" + "y".repeat(100)
    val splitErrorBody =
        """{"jsonrpc":"2.0","id":2,"result":{"isError":true,"content":[{"type":"text","text":""" +
            """"${McpJsonRpc.jsonEscape(splitError)}"}]}}"""
    assertEquals(
        SpeakStreamResponse.ToolError("e".repeat(4095)),
        parseSpeakStreamResponse(ByteArrayInputStream(splitErrorBody.toByteArray(Charsets.UTF_8)), ByteArrayOutputStream()),
    )
    val atCapError = "e".repeat(4094) + "\uD83D\uDE00"
    val atCapErrorBody =
        """{"jsonrpc":"2.0","id":2,"result":{"isError":true,"content":[{"type":"text","text":""" +
            """"${McpJsonRpc.jsonEscape(atCapError)}"}]}}"""
    assertEquals(
        SpeakStreamResponse.ToolError(atCapError),
        parseSpeakStreamResponse(ByteArrayInputStream(atCapErrorBody.toByteArray(Charsets.UTF_8)), ByteArrayOutputStream()),
    )
}

// Language metadata is a short code for display, like mime_type:
// past the 1024-char cap it reads as absent instead of handing
// the UI a megabyte-long "language", and a blank STT language
// reads as absent like a blank source_language already did.
// Transcript/translation text is unaffected. Top-level for
// detekt LargeClass headroom.
private fun assertLanguageMetadataBounded() {
    for ((language, expected) in listOf("l".repeat(1024) to "l".repeat(1024), "l".repeat(1025) to null, "  " to null)) {
        val inner = """{"transcript":"hello","language":"$language"}"""
        val block = JsonValue.JsonObject(mapOf("type" to JsonValue.JsonString("text"), "text" to JsonValue.JsonString(inner)))
        val result = JsonValue.JsonObject(mapOf("content" to JsonValue.JsonArray(listOf(block))))
        val parsed = McpJsonRpc.parseToolsCallResult(result)
        assertEquals(expected, parsed.language)
        assertEquals("hello", parsed.transcript)
        val translated = """{"translation":"hola","source_language":"$language"}"""
        val tBlock = JsonValue.JsonObject(mapOf("type" to JsonValue.JsonString("text"), "text" to JsonValue.JsonString(translated)))
        val tResult = JsonValue.JsonObject(mapOf("content" to JsonValue.JsonArray(listOf(tBlock))))
        val tParsed = parseTranslateResult(tResult)
        assertEquals(expected, tParsed.sourceLanguage)
        assertEquals("hola", tParsed.translation)
    }
}

// A string response id is bounded like the server-side request
// id guard (slice 707: string ids up to 128 chars): this client
// only ever sends small integer ids, so a longer string id
// cannot be an echo of one and must not ride through unbounded
// on either reply shape. Top-level for detekt LargeClass
// headroom.
private fun assertResponseStringIdBounded() {
    val atCap = "i".repeat(128)
    val parsed = McpJsonRpc.parseResponse("""{"jsonrpc":"2.0","id":"$atCap","result":{}}""")
    assertEquals(JsonValue.JsonString(atCap), (parsed as McpResponse.Success).id)
    val overCap = "i".repeat(129)
    val bodies =
        listOf(
            """{"jsonrpc":"2.0","id":"$overCap","result":{}}""",
            """{"jsonrpc":"2.0","id":"$overCap","error":{"code":-32601,"message":"x"}}""",
        )
    for (body in bodies) {
        try {
            McpJsonRpc.parseResponse(body)
            throw AssertionError("accepted overlong string id reply")
        } catch (expected: McpProtocolException) {
            // Overlong string id is rejected.
        }
    }
}

// A numeric response id must be a whole number in Int range:
// this client only sends Int ids, and JSON-RPC 2.0 section 5
// says ids SHOULD NOT contain fractional parts, so 1.5, 1.0,
// 1e2, 1e999 (non-finite), and an out-of-range integer cannot
// be an echo of one. Top-level for detekt LargeClass headroom.
private fun assertResponseNumericIdWhole() {
    val whole = McpJsonRpc.parseResponse("""{"jsonrpc":"2.0","id":-2147483648,"result":{}}""")
    assertEquals(JsonValue.JsonNumber("-2147483648"), (whole as McpResponse.Success).id)
    val badIds =
        listOf("1.5", "1.0", "1e2", "1e999", "-1e999", "2147483648", "-2147483649", "99999999999999999999")
    for (bad in badIds) {
        for (tail in listOf(""""result":{}""", """"error":{"code":-32601,"message":"x"}""")) {
            try {
                McpJsonRpc.parseResponse("""{"jsonrpc":"2.0","id":$bad,$tail}""")
                throw AssertionError("accepted non-whole numeric id reply: $bad")
            } catch (expected: McpProtocolException) {
                // Fractional/non-finite/out-of-range numeric id is rejected.
            }
        }
    }
}

// Whole numbers parse as ids; fraction/exponent forms are
// valid JSON numbers, judged in the result since a fractional
// id is rejected as an id. Top-level for detekt LargeClass
// headroom.
private fun assertStrictNumberForms() {
    for (valid in listOf("0", "-0", "10", "-32601")) {
        val parsed = McpJsonRpc.parseResponse("""{"jsonrpc":"2.0","id":$valid,"result":{}}""")
        assertEquals(JsonValue.JsonNumber(valid), (parsed as McpResponse.Success).id)
    }
    for (valid in listOf("1.5", "-2.5e-3", "1E+2")) {
        val parsed = McpJsonRpc.parseResponse("""{"jsonrpc":"2.0","id":1,"result":{"n":$valid}}""")
        val result = (parsed as McpResponse.Success).result as JsonValue.JsonObject
        assertEquals(JsonValue.JsonNumber(valid), result.entries["n"])
    }
}

// Only code/message/data belong in an error object (JSON-RPC
// 2.0 section 5.1); any other member is rejected, mirroring
// the unknown top-level member guard. The data member itself
// stays tolerated. Top-level for detekt LargeClass headroom.
private fun assertUnknownErrorMembersRejected() {
    val withData =
        McpJsonRpc.parseResponse(
            """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"x","data":{"a":1}}}""",
        )
    assertEquals(-32601, (withData as McpResponse.Error).code)
    val unknownErrorMembers =
        listOf(
            """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"x","extra":1}}""",
            """{"jsonrpc":"2.0","id":2,"error":{"extra":1,"code":-32601,"message":"x"}}""",
            """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"x","mesage":"y"}}""",
            """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"x","result":{}}}""",
        )
    for (body in unknownErrorMembers) {
        try {
            McpJsonRpc.parseResponse(body)
            throw AssertionError("accepted unknown error-member reply: $body")
        } catch (expected: McpProtocolException) {
            // Unknown error-object member is rejected.
        }
    }
}

// A present isError that is not a boolean is not a result: it
// defaulted to false, so a tool error flagged "true"/1/null
// read its error text as a transcript, description,
// translation, summary, or speech. Missing stays tolerated
// (bare-text cases above). Top-level for detekt LargeClass
// headroom.
private fun assertNonBooleanIsErrorRejected() {
    val badValues =
        listOf(
            JsonValue.JsonString("true"),
            JsonValue.JsonNumber("1"),
            JsonValue.JsonNull,
            JsonValue.JsonObject(emptyMap()),
            JsonValue.JsonArray(emptyList()),
        )
    for (bad in badValues) {
        val block =
            JsonValue.JsonObject(
                mapOf(
                    "type" to JsonValue.JsonString("text"),
                    "text" to JsonValue.JsonString("synthesis failed"),
                ),
            )
        val result =
            JsonValue.JsonObject(
                mapOf(
                    "content" to JsonValue.JsonArray(listOf(block)),
                    "isError" to bad,
                ),
            )
        val parsers: List<() -> Any> =
            listOf(
                { McpJsonRpc.parseToolsCallResult(result) },
                { McpJsonRpc.parseSpeakResult(result) },
                { parseDescribeResult(result) },
                { parseTranslateResult(result) },
                { parseSummarizeResult(result) },
            )
        for (parse in parsers) {
            try {
                parse()
                throw AssertionError("accepted non-boolean isError: $bad")
            } catch (expected: McpProtocolException) {
                // Non-boolean isError is rejected.
            }
        }
    }
}

// A content block's text is read before its type is known
// when text comes first, so a block that never confirms
// type:"text" (image, missing, or non-string type) streamed
// its audio ahead of the real text block and the reply read
// as Audio with both concatenated. Such a reply is a
// protocol error instead; text before a confirming
// type:"text" still streams, and an isError reply still
// reads its error text. Top-level for detekt headroom.
private fun assertUnconfirmedTextBlockNotStreamed() {
    val inner = McpJsonRpc.jsonEscape("""{"audio_base64":"UklGRg=="}""")
    val validBlock = """{"type":"text","text":"$inner"}"""
    val unconfirmedBlocks =
        listOf(
            """{"text":"$inner","type":"image"}""",
            """{"text":"$inner"}""",
            """{"type":7,"text":"$inner"}""",
        )
    for (block in unconfirmedBlocks) {
        val body =
            """{"jsonrpc":"2.0","id":2,"result":{"content":[$block,$validBlock],"isError":false}}"""
        val response =
            parseSpeakStreamResponse(
                ByteArrayInputStream(body.toByteArray(Charsets.UTF_8)),
                ByteArrayOutputStream(),
            )
        assertTrue("Expected ProtocolError for $block, got $response", response is SpeakStreamResponse.ProtocolError)
    }
    val confirmedBody =
        """{"jsonrpc":"2.0","id":2,"result":{"content":[{"text":"$inner","type":"text"}],"isError":false}}"""
    val confirmedOut = ByteArrayOutputStream()
    val confirmed =
        parseSpeakStreamResponse(ByteArrayInputStream(confirmedBody.toByteArray(Charsets.UTF_8)), confirmedOut)
    assertEquals(SpeakStreamResponse.Audio(null, null), confirmed)
    assertArrayEquals(byteArrayOf(0x52, 0x49, 0x46, 0x46), confirmedOut.toByteArray())
    val errorBody =
        """{"jsonrpc":"2.0","id":2,"result":{"isError":true,"content":""" +
            """[{"text":"boom","type":"image"},{"type":"text","text":"real error"}]}}"""
    val errorOut = ByteArrayOutputStream()
    val error = parseSpeakStreamResponse(ByteArrayInputStream(errorBody.toByteArray(Charsets.UTF_8)), errorOut)
    assertEquals(SpeakStreamResponse.ToolError("real error"), error)
    assertEquals(0, errorOut.size())
}

// An inner JSON object without a string transcript fell
// back to the raw text, so {"transcript":123} or a
// transcript-less object was inserted into the message as
// literal JSON. The translate/summarize/describe parsers
// throw on the same shape; a bare (non-JSON) transcript
// still works. Top-level for detekt headroom.
private fun assertTranscriptlessJsonObjectRejected() {
    val badTexts =
        listOf(
            """{"transcript":123}""",
            """{"transcript":null}""",
            """{"transcript":["hi"]}""",
            """{"language":"en"}""",
            """{}""",
        )
    for (bad in badTexts) {
        val block =
            JsonValue.JsonObject(mapOf("type" to JsonValue.JsonString("text"), "text" to JsonValue.JsonString(bad)))
        val result = JsonValue.JsonObject(mapOf("content" to JsonValue.JsonArray(listOf(block))))
        try {
            McpJsonRpc.parseToolsCallResult(result)
            throw AssertionError("accepted transcript-less JSON object: $bad")
        } catch (expected: McpProtocolException) {
            // Transcript-less JSON object is rejected.
        }
    }
}

// An inner JSON array is structured payload with no field to
// read, but it parsed as non-object and fell back to the raw
// text in all four bare-text parsers, so ["hi"] was inserted
// as literal JSON. Number/boolean/quoted-string text stays
// bare (plausible spoken or translated words). Top-level for
// detekt headroom.
private fun assertInnerJsonArrayRejected() {
    val badTexts = listOf("""["hi"]""", "[]", """[["hi"]]""", "[123]")
    for (bad in badTexts) {
        val block =
            JsonValue.JsonObject(mapOf("type" to JsonValue.JsonString("text"), "text" to JsonValue.JsonString(bad)))
        val result = JsonValue.JsonObject(mapOf("content" to JsonValue.JsonArray(listOf(block))))
        val parsers: List<() -> Any> =
            listOf(
                { McpJsonRpc.parseToolsCallResult(result) },
                { parseDescribeResult(result) },
                { parseTranslateResult(result) },
                { parseSummarizeResult(result) },
            )
        for (parse in parsers) {
            try {
                parse()
                throw AssertionError("accepted inner JSON array: $bad")
            } catch (expected: McpProtocolException) {
                // Inner JSON array is rejected.
            }
        }
    }
}

// A leading UTF-8 BOM is transport framing a server or
// proxy may add, not part of the reply: ahead of a
// plain-JSON body it hid the object, ahead of an SSE
// stream it hid the first data line, and parseResponse
// rejected the reply as malformed. Top-level for detekt
// LargeClass headroom.
private fun assertBomReplyFraming() {
    assertEquals(listOf("{\"a\":1}"), McpJsonRpc.extractSseData("\uFEFFdata: {\"a\":1}\n\n"))
    assertEquals(
        listOf("{\"jsonrpc\":\"2.0\",\"id\":1}"),
        McpJsonRpc.extractSseData("\uFEFF{\"jsonrpc\":\"2.0\",\"id\":1}"),
    )
    val bomParsed = McpJsonRpc.parseResponse("\uFEFF{\"jsonrpc\":\"2.0\",\"id\":1,\"result\":{}}")
    assertTrue(bomParsed is McpResponse.Success)
}

// Same framing on the streaming speak parser: a BOM sent
// a plain-JSON reply down the SSE path and hid an SSE
// stream's first line, so both read as unreadable.
private fun assertBomSpeakStreamFraming(
    sse: String,
    raw: ByteArray,
) {
    val payload = sse.substringAfterLast("data: ").trim()
    // The same framing ahead of an SSE data payload: the
    // buffered parser accepts it (extractSseData hands the
    // payload to parseResponse, which strips one BOM), so
    // the streaming parser must not skip the frame.
    val bomBodies =
        listOf(
            "\uFEFF$sse",
            "\uFEFF$payload",
            "data: \uFEFF$payload\r\n\r\n",
            "data:\uFEFF$payload\r\n\r\n",
        )
    for (bomBody in bomBodies) {
        val bomOut = ByteArrayOutputStream()
        val bomResponse = parseSpeakStreamResponse(ByteArrayInputStream(bomBody.toByteArray(Charsets.UTF_8)), bomOut)
        assertEquals(SpeakStreamResponse.Audio("audio/wav", 0.5), bomResponse)
        assertArrayEquals(raw, bomOut.toByteArray())
    }
    // The same framing inside the tool text: a BOM ahead of
    // the inner speech JSON read as a protocol error here
    // and as literal JSON / no audio in the buffered parsers.
    val b64 = Base64.getEncoder().encodeToString(raw)
    val innerText = McpJsonRpc.jsonEscape("\uFEFF{\"audio_base64\":\"$b64\",\"mime_type\":\"audio/wav\"}")
    val body = """{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","text":"$innerText"}]}}"""
    val out = ByteArrayOutputStream()
    val response = parseSpeakStreamResponse(ByteArrayInputStream(body.toByteArray(Charsets.UTF_8)), out)
    assertEquals(SpeakStreamResponse.Audio("audio/wav", null), response)
    assertArrayEquals(raw, out.toByteArray())
}

// A BOM ahead of the inner tool-text JSON (the framing
// slice 773 strips from the reply itself) hid the object:
// transcript/translate/summarize/describe fell back to
// showing the literal JSON as bare text, and speak failed
// as not JSON. Top-level for detekt LargeClass headroom.
private fun assertInnerBomToolText() {
    val bom = "\uFEFF"
    assertEquals(
        "hello",
        McpJsonRpc.parseToolsCallResult(speakResult("$bom{\"transcript\":\"hello\"}", isError = false)).transcript,
    )
    assertEquals(
        "hola",
        parseTranslateResult(speakResult("$bom{\"translation\":\"hola\"}", isError = false)).translation,
    )
    assertEquals(
        "short",
        parseSummarizeResult(speakResult("$bom{\"summary\":\"short\"}", isError = false)).summary,
    )
    assertEquals(
        "a house",
        parseDescribeResult(speakResult("$bom{\"description\":\"a house\"}", isError = false)).description,
    )
    val audio = McpJsonRpc.parseSpeakResult(speakResult("$bom{\"audio_base64\":\"QUJD\"}", isError = false))
    assertArrayEquals(byteArrayOf(0x41, 0x42, 0x43), audio.audioBytes)
}

// The client never correlated a reply's id with the id it
// sent: the first parseable frame won, so a frame answering
// some other request (or carrying a string id this client
// never sends) read as the initialize/tools-call reply, and
// the streaming speak parser streamed its audio. Foreign-id
// frames are now skipped like notifications in both parsers,
// so a later frame answering this request still lands.
// Top-level for detekt LargeClass headroom.
private fun assertResponseIdCorrelation() {
    val foreign = """{"jsonrpc":"2.0","id":3,"result":{"foreign":true}}"""
    val stringId = """{"jsonrpc":"2.0","id":"2","result":{"foreign":true}}"""
    val own = """{"jsonrpc":"2.0","id":2,"result":{"own":true}}"""
    assertNull(parseResponseBody(foreign, 2))
    assertNull(parseResponseBody(stringId, 2))
    assertTrue(parseResponseBody(own, 2) is McpResponse.Success)
    val sse = "data: $foreign\r\n\r\ndata: $stringId\r\n\r\ndata: $own\r\n\r\n"
    val parsed = parseResponseBody(sse, 2) as McpResponse.Success
    assertTrue(parsed.result.toString().contains("own"))
    val foreignError = """{"jsonrpc":"2.0","id":9,"error":{"code":-32601,"message":"not yours"}}"""
    assertNull(parseResponseBody(foreignError, 2))

    val raw = byteArrayOf(0x52, 0x49, 0x46, 0x46)
    val b64 = Base64.getEncoder().encodeToString(raw)
    val innerText = McpJsonRpc.jsonEscape("""{"audio_base64":"$b64","mime_type":"audio/wav"}""")

    val speakTemplate =
        """{"jsonrpc":"2.0","id":ID,"result":{"content":[{"type":"text","text":"$innerText"}]}}"""
    for (badId in listOf("3", "\"2\"")) {
        val out = ByteArrayOutputStream()
        val response =
            parseSpeakStreamResponse(ByteArrayInputStream(speakTemplate.replace("ID", badId).toByteArray(Charsets.UTF_8)), out, 2)
        assertEquals(SpeakStreamResponse.UnreadableReply, response)
        assertEquals(0, out.size())
    }
    val sseSpeak = "data: ${speakTemplate.replace("ID", "3")}\r\n\r\ndata: ${speakTemplate.replace("ID", "2")}\r\n\r\n"
    val sseOut = ByteArrayOutputStream()
    val sseResponse =
        parseSpeakStreamResponse(ByteArrayInputStream(sseSpeak.toByteArray(Charsets.UTF_8)), sseOut, 2)
    assertEquals(SpeakStreamResponse.Audio("audio/wav", null), sseResponse)
    assertArrayEquals(raw, sseOut.toByteArray())
}

// The initialize handshake accepted any success object, so
// a malformed initialize result opened the session and
// only failed later on the first real call. Present-but-
// wrong members now fail the handshake (client cases in
// McpClientTest); missing members, any string version,
// and unknown members stay tolerated here.
// Top-level for detekt LargeClass headroom.
private fun assertInitializeResultShape() {
    fun result(json: String): JsonValue {
        val frame = """{"jsonrpc":"2.0","id":1,"result":$json}"""
        return (McpJsonRpc.parseResponse(frame) as McpResponse.Success).result
    }
    assertTrue(isInitializeResult(result("{}")))
    assertTrue(isInitializeResult(result("""{"protocolVersion":"2024-11-05"}""")))
    assertTrue(
        isInitializeResult(
            result(
                """{"protocolVersion":"2025-03-26","capabilities":{"tools":{}},""" +
                    """"serverInfo":{"name":"test","version":"0"},"instructions":"hi"}""",
            ),
        ),
    )
    assertFalse(isInitializeResult(JsonValue.JsonString("nope")))
    assertFalse(isInitializeResult(result("""{"capabilities":null}""")))
    assertFalse(isInitializeResult(result("""{"serverInfo":{"name":null}}""")))
    // Capabilities' inner members get the same present-but-
    // wrong treatment the server side gives client
    // capabilities: a known capability that is not an object,
    // or a non-boolean listChanged/subscribe inside one,
    // is not an initialize result. Unknown capability
    // members stay tolerated (extensions).
    assertTrue(
        isInitializeResult(
            result(
                """{"capabilities":{"tools":{"listChanged":true},"resources":{"subscribe":false,""" +
                    """"listChanged":true},"prompts":{"listChanged":false},"logging":{},"completions":{},"x-custom":1}}""",
            ),
        ),
    )
    assertFalse(isInitializeResult(result("""{"capabilities":{"tools":true}}""")))
    assertFalse(isInitializeResult(result("""{"capabilities":{"logging":null}}""")))
    assertFalse(isInitializeResult(result("""{"capabilities":{"tools":{"listChanged":"yes"}}}""")))
    assertFalse(isInitializeResult(result("""{"capabilities":{"resources":{"subscribe":1}}}""")))
    assertFalse(isInitializeResult(result("""{"capabilities":{"prompts":{"listChanged":null}}}""")))
    // serverInfo's remaining Implementation members and the
    // top-level instructions get the same treatment: title
    // and websiteUrl are strings, icons is an array of icon
    // objects (string src/mimeType, string-array sizes,
    // theme "light"/"dark"), instructions is a string.
    // Present-but-wrong opened the session unchecked.
    assertTrue(
        isInitializeResult(
            result(
                """{"instructions":"be brief","serverInfo":{"name":"test","version":"0",""" +
                    """"title":"Test","websiteUrl":"https://example.com","icons":[{"src":"https://example.com/i.png",""" +
                    """"mimeType":"image/png","sizes":["48x48"],"theme":"dark"}]}}""",
            ),
        ),
    )
    assertFalse(isInitializeResult(result("""{"instructions":7}""")))
    assertFalse(isInitializeResult(result("""{"serverInfo":{"title":null}}""")))
    assertFalse(isInitializeResult(result("""{"serverInfo":{"websiteUrl":7}}""")))
    assertFalse(isInitializeResult(result("""{"serverInfo":{"icons":"i.png"}}""")))
    assertFalse(isInitializeResult(result("""{"serverInfo":{"icons":["i.png"]}}""")))
    assertFalse(isInitializeResult(result("""{"serverInfo":{"icons":[{"src":7}]}}""")))
    assertFalse(isInitializeResult(result("""{"serverInfo":{"icons":[{"mimeType":null}]}}""")))
    assertFalse(isInitializeResult(result("""{"serverInfo":{"icons":[{"sizes":"48x48"}]}}""")))
    assertFalse(isInitializeResult(result("""{"serverInfo":{"icons":[{"sizes":[48]}]}}""")))
    assertFalse(isInitializeResult(result("""{"serverInfo":{"icons":[{"theme":"blue"}]}}""")))
}

// SSE joins an event's data: lines with newlines, so a
// server that pretty-prints its JSON (or splits a long
// frame) sends one reply across several data: lines.
// Each line alone is not JSON, so the reply was skipped
// unread. The joined run is a fallback candidate after
// the individual payloads, so sloppy servers that send
// whole frames on consecutive data: lines with no blank
// line between still read frame by frame.
private fun assertSseMultiLineData() {
    val split =
        "data: {\"jsonrpc\":\"2.0\",\"id\":2,\n" +
            "data: \"result\":{\"ok\":true}}\n\n"
    assertEquals(
        listOf(
            "{\"jsonrpc\":\"2.0\",\"id\":2,",
            "\"result\":{\"ok\":true}}",
            "{\"jsonrpc\":\"2.0\",\"id\":2,\n\"result\":{\"ok\":true}}",
        ),
        McpJsonRpc.extractSseData(split),
    )
    assertTrue(parseResponseBody(split, 2) is McpResponse.Success)
    // Pretty-printed over three lines, [DONE] right after
    // with no blank line: the terminator is not part of
    // the reply.
    val pretty =
        "data: {\n" +
            "data: \"jsonrpc\":\"2.0\",\"id\":2,\"error\":{\"code\":-1,\"message\":\"no\"}\n" +
            "data: }\n" +
            "data: [DONE]\n"
    assertTrue(parseResponseBody(pretty, 2) is McpResponse.Error)
    // An empty data: line inside the run contributes its
    // newline and does not end the event.
    val gapped =
        "data: {\"jsonrpc\":\"2.0\",\"id\":2,\n" +
            "data:\n" +
            "data: \"result\":{}}\n\n"
    assertTrue(parseResponseBody(gapped, 2) is McpResponse.Success)
    // Whole frames on consecutive data: lines keep reading
    // individually: a foreign frame first does not hide
    // the reply answering this request behind the join.
    val consecutive =
        "data: {\"jsonrpc\":\"2.0\",\"id\":3,\"result\":{}}\n" +
            "data: {\"jsonrpc\":\"2.0\",\"id\":2,\"result\":{}}\n"
    assertTrue(parseResponseBody(consecutive, 2) is McpResponse.Success)
    // A split foreign frame joins, is skipped by id, and
    // the own reply after the blank line still lands.
    val foreignSplit =
        "data: {\"jsonrpc\":\"2.0\",\"id\":3,\n" +
            "data: \"result\":{}}\n\n" +
            "data: {\"jsonrpc\":\"2.0\",\"id\":2,\"result\":{}}\n\n"
    assertTrue(parseResponseBody(foreignSplit, 2) is McpResponse.Success)
    assertNull(parseResponseBody(foreignSplit, 9))
    assertSseSpeakMultiLineData()
}

// The streaming speak parser stopped at the first data:
// line's end, so a speak reply split or pretty-printed
// across data: lines (the framing slice 781 taught the
// buffered parser) was skipped unread and the reply read
// as unreadable. The joined run now streams as one frame;
// a frame complete on its first line still wins on its
// own, so whole frames and a malformed-complete frame on
// consecutive data: lines keep reading frame by frame.
private fun assertSseSpeakMultiLineData() {
    val raw = byteArrayOf(0x52, 0x49, 0x46, 0x46)
    val b64 = Base64.getEncoder().encodeToString(raw)
    val innerText = McpJsonRpc.jsonEscape("""{"audio_base64":"$b64","mime_type":"audio/wav"}""")
    val result = "\"result\":{\"content\":[{\"type\":\"text\",\"text\":\"$innerText\"}]}"
    val split =
        "data: {\"jsonrpc\":\"2.0\",\"id\":2,\r\n" +
            "data: $result}\r\n\r\n"
    val pretty =
        "data: {\n" +
            "data: \"jsonrpc\":\"2.0\",\"id\":2,\n" +
            "data:\n" +
            "data: $result\n" +
            "data: }\n" +
            "data: [DONE]\n"
    for (body in listOf(split, pretty)) {
        val out = ByteArrayOutputStream()
        val response = parseSpeakStreamResponse(ByteArrayInputStream(body.toByteArray(Charsets.UTF_8)), out, 2)
        assertEquals(SpeakStreamResponse.Audio("audio/wav", null), response)
        assertArrayEquals(raw, out.toByteArray())
    }
    // Whole frames on consecutive data: lines, no blank
    // line: the foreign frame is skipped by id and the own
    // frame behind it still lands, unjoined.
    val own = "{\"jsonrpc\":\"2.0\",\"id\":2,$result}"
    val foreign = "{\"jsonrpc\":\"2.0\",\"id\":3,$result}"
    val consecutive = "data: $foreign\ndata: $own\n"
    val consecutiveOut = ByteArrayOutputStream()
    val consecutiveResponse =
        parseSpeakStreamResponse(ByteArrayInputStream(consecutive.toByteArray(Charsets.UTF_8)), consecutiveOut, 2)
    assertEquals(SpeakStreamResponse.Audio("audio/wav", null), consecutiveResponse)
    assertArrayEquals(raw, consecutiveOut.toByteArray())
    // A malformed-complete first frame (bad version) does
    // not drain the own frame on the next data: line.
    val badVersion = "{\"jsonrpc\":\"1.0\",\"id\":2,$result}"
    val badFirst = "data: $badVersion\ndata: $own\n"
    val badFirstOut = ByteArrayOutputStream()
    val badFirstResponse =
        parseSpeakStreamResponse(ByteArrayInputStream(badFirst.toByteArray(Charsets.UTF_8)), badFirstOut, 2)
    assertEquals(SpeakStreamResponse.Audio("audio/wav", null), badFirstResponse)
    assertArrayEquals(raw, badFirstOut.toByteArray())
    // A split frame with junk on a later data: line of the
    // same run is not the reply: the joined run fails and
    // the own frame after the blank line still lands.
    val junkRun =
        "data: {\"jsonrpc\":\"2.0\",\"id\":2,\n" +
            "data: \"error\":{\"code\":-1,\"message\":\"no\"}}\n" +
            "data: junk\n\n" +
            "data: {\"jsonrpc\":\"2.0\",\"id\":2,\"error\":{\"code\":-32601,\"message\":\"Method not found\"}}\n\n"
    assertEquals(
        SpeakStreamResponse.RpcError(-32601, "Method not found"),
        parseSpeakStreamResponse(ByteArrayInputStream(junkRun.toByteArray(Charsets.UTF_8)), ByteArrayOutputStream(), 2),
    )
    // Junk after a complete frame on its own line fails
    // that frame; its audio already streamed and cannot
    // be taken back, so the own frame behind it must not
    // append to it and read as a clean reply. The reply
    // is unreadable and the caller discards the partial
    // output, as on any failure.
    val junkSameLine = "data: $own junk\ndata: $own\n"
    assertEquals(
        SpeakStreamResponse.UnreadableReply,
        parseSpeakStreamResponse(ByteArrayInputStream(junkSameLine.toByteArray(Charsets.UTF_8)), ByteArrayOutputStream(), 2),
    )
}
