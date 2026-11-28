package com.teleflip.app.mcp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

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
        val json = McpJsonRpc.buildInitializedNotification()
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
    fun testJsonEscape() {
        assertEquals("\\\"a\\\\b\\nc\\u0001d", McpJsonRpc.jsonEscape("\"a\\b\nc\u0001d"))
    }

    @Test
    fun testExtractSseDataSkipsDoneAndNonDataLines() {
        val body = "event: message\ndata: {\"a\":1}\n\ndata: [DONE]\n\ndata: {\"b\":2}\n\n"
        assertEquals(listOf("{\"a\":1}", "{\"b\":2}"), McpJsonRpc.extractSseData(body))
    }

    @Test
    fun testExtractSseDataPassesPlainJsonThrough() {
        val body = "  {\"jsonrpc\":\"2.0\",\"id\":1}  "
        assertEquals(listOf("{\"jsonrpc\":\"2.0\",\"id\":1}"), McpJsonRpc.extractSseData(body))
    }

    @Test
    fun testParseResponseSuccess() {
        val parsed = McpJsonRpc.parseResponse("""{"jsonrpc":"2.0","id":1,"result":{"protocolVersion":"2025-03-26"}}""")
        val success = parsed as McpResponse.Success
        assertEquals(JsonValue.JsonNumber("1"), success.id)
        val result = success.result as JsonValue.JsonObject
        assertEquals(JsonValue.JsonString("2025-03-26"), result.entries["protocolVersion"])
    }

    @Test
    fun testParseResponseError() {
        val parsed = McpJsonRpc.parseResponse("""{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"Method not found"}}""")
        val error = parsed as McpResponse.Error
        assertEquals(-32601, error.code)
        assertEquals("Method not found", error.message)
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

    @Test(expected = McpProtocolException::class)
    fun testParseSpeakResultRejectsMissingAudio() {
        val result = speakResult("""{"mime_type":"audio/wav","duration_seconds":1.5}""", isError = false)
        McpJsonRpc.parseSpeakResult(result)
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
}
