package com.teleflip.app.mcp

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class McpClientTest {
    private val config = McpConfig("https://example.com", "token-1", true)

    @Test
    fun testRoundTripReturnsTranscript() {
        runBlocking {
            val transport = successTransport("hello world")
            val outcome = McpClient(transport, config).transcribeAudioFile(tempAudioFile("fake-audio"), "audio/mp4", "en")
            val success = outcome as TranscribeOutcome.Success
            assertEquals("hello world", success.result.transcript)
            assertEquals("en", success.result.language)

            assertEquals(3, transport.requests.size)
            assertTrue(transport.requests[0].body.contains("\"method\":\"initialize\""))
            assertTrue(transport.requests[1].body.contains("notifications/initialized"))
            assertTrue(transport.requests[2].body.contains("transcribe_audio"))
            assertTrue(transport.requests[2].body.contains("ZmFrZS1hdWRpbw=="))
            assertEquals("https://example.com/mcp", transport.requests[0].url)
        }
    }

    @Test
    fun testSessionIdIsCarriedAfterInitialize() {
        runBlocking {
            val audioFile = tempAudioFile()
            val transport = successTransport()
            McpClient(transport, config).transcribeAudioFile(audioFile, "audio/mp4", null)
            assertFalse(transport.requests[0].headers.containsKey("Mcp-Session-Id"))
            assertEquals("sess-1", transport.requests[1].headers["Mcp-Session-Id"])
            assertEquals("sess-1", transport.requests[2].headers["Mcp-Session-Id"])

            // The session id is server-controlled and is echoed
            // in a header on every later request. The MCP spec
            // restricts it to visible ASCII (0x21-0x7E); echoing
            // anything else (blank, spaces, controls, non-ASCII)
            // makes the platform header writer throw, and an
            // unbounded value bloats every request. An unusable
            // id is dropped instead of echoed, and the call
            // still goes ahead without it.
            val atCap = "s".repeat(512)
            val cases =
                listOf<Pair<String, String?>>(
                    "abcXYZ-._~+/=09" to "abcXYZ-._~+/=09",
                    atCap to atCap,
                    "" to null,
                    "   " to null,
                    "sess 1" to null,
                    "sess\t1" to null,
                    "sess\r\nX-Evil: 1" to null,
                    "sess\u007F1" to null,
                    "sess\u00E91" to null,
                    "s".repeat(513) to null,
                )
            for ((sessionId, expected) in cases) {
                val caseTransport =
                    FakeMcpTransport { request ->
                        when {
                            request.body.contains("\"method\":\"initialize\"") ->
                                McpHttpResponse(200, mapOf("Mcp-Session-Id" to sessionId), initializeResponse().body)
                            request.body.contains("notifications/initialized") ->
                                McpHttpResponse(200, emptyMap(), "")
                            else -> transcribeSuccessResponse()
                        }
                    }
                val outcome =
                    McpClient(caseTransport, config).transcribeAudioFile(audioFile, "audio/mp4", null)
                assertTrue(outcome is TranscribeOutcome.Success)
                assertFalse(caseTransport.requests[0].headers.containsKey("Mcp-Session-Id"))
                assertEquals(expected, caseTransport.requests[1].headers["Mcp-Session-Id"])
                assertEquals(expected, caseTransport.requests[2].headers["Mcp-Session-Id"])
            }
        }
    }

    @Test
    fun testProtocolVersionHeaderCarriedAfterInitialize() {
        runBlocking {
            val audioFile = tempAudioFile()
            // Streamable HTTP servers from the 2025-06-18
            // revision on require an MCP-Protocol-Version
            // header on every request after initialize,
            // carrying the negotiated version; without it
            // they answer 400 and the call fails after a
            // clean handshake. A missing or unusable
            // negotiated version (empty, overlong, or
            // carrying header-breaking characters) falls
            // back to the pinned version instead of putting
            // server-controlled junk in a header.
            val cases =
                listOf(
                    """{"protocolVersion":"2025-06-18"}""" to "2025-06-18",
                    "{}" to "2025-03-26",
                    """{"protocolVersion":""}""" to "2025-03-26",
                    """{"protocolVersion":"2025-06-18\r\nX-Evil: 1"}""" to "2025-03-26",
                    "{\"protocolVersion\":\"" + "a".repeat(33) + "\"}" to "2025-03-26",
                )
            for ((result, expected) in cases) {
                val body = """{"jsonrpc":"2.0","id":1,"result":$result}"""
                val transport =
                    FakeMcpTransport { request ->
                        when {
                            request.body.contains("\"method\":\"initialize\"") ->
                                McpHttpResponse(200, emptyMap(), body)
                            request.body.contains("notifications/initialized") ->
                                McpHttpResponse(200, emptyMap(), "")
                            else -> transcribeSuccessResponse()
                        }
                    }
                McpClient(transport, config).transcribeAudioFile(audioFile, "audio/mp4", null)
                assertFalse(transport.requests[0].headers.containsKey("MCP-Protocol-Version"))
                assertEquals(expected, transport.requests[1].headers["MCP-Protocol-Version"])
                assertEquals(expected, transport.requests[2].headers["MCP-Protocol-Version"])
            }
        }
    }

    @Test
    fun testBearerTokenSentOnlyWhenNonBlank() {
        runBlocking {
            val audioFile = tempAudioFile()
            val withToken = successTransport()
            McpClient(withToken, config).transcribeAudioFile(audioFile, "audio/mp4", null)
            assertEquals("Bearer token-1", withToken.requests[0].headers["Authorization"])

            val withoutToken = successTransport()
            McpClient(withoutToken, config.copy(bearerToken = "")).transcribeAudioFile(audioFile, "audio/mp4", null)
            assertFalse(withoutToken.requests[0].headers.containsKey("Authorization"))

            // The saved token is echoed in the Authorization
            // header on every request. A pasted token often
            // carries surrounding whitespace, which is trimmed;
            // a token with internal spaces, controls, or
            // non-ASCII (or an unbounded one) would make the
            // platform header writer throw out of a call that
            // promises never to throw, or inject extra header
            // lines. An unusable token is dropped and the call
            // goes ahead without it, so the server's own auth
            // answer surfaces instead of a crash.
            val atCap = "t".repeat(8192)
            val cases =
                listOf<Pair<String, String?>>(
                    "abcXYZ-._~+/=09" to "Bearer abcXYZ-._~+/=09",
                    "  token-1\n" to "Bearer token-1",
                    atCap to "Bearer $atCap",
                    "   " to null,
                    "tok en" to null,
                    "tok\ten" to null,
                    "tok\r\nX-Evil: 1" to null,
                    "tok\u007Fen" to null,
                    "tok\u00E9en" to null,
                    "t".repeat(8193) to null,
                )
            for ((token, expected) in cases) {
                val caseTransport = successTransport()
                val outcome =
                    McpClient(caseTransport, config.copy(bearerToken = token))
                        .transcribeAudioFile(audioFile, "audio/mp4", null)
                assertTrue(outcome is TranscribeOutcome.Success)
                for (request in caseTransport.requests) {
                    assertEquals(expected, request.headers["Authorization"])
                }
            }
        }
    }

    @Test
    fun testNotConfiguredShortCircuits() {
        runBlocking {
            val transport = successTransport()
            val outcome = McpClient(transport, config.copy(enabled = false)).transcribeAudioFile(tempAudioFile(), "audio/mp4", null)
            assertEquals(TranscribeOutcome.Failure(McpFailure.NotConfigured), outcome)
            assertTrue(transport.requests.isEmpty())
        }
    }

    @Test
    fun testInitializeNon2xxIsProtocolFailure() {
        runBlocking {
            val transport = FakeMcpTransport { McpHttpResponse(404, emptyMap(), "not found") }
            val outcome = McpClient(transport, config).transcribeAudioFile(tempAudioFile(), "audio/mp4", null)
            val failure = (outcome as TranscribeOutcome.Failure).failure as McpFailure.Protocol
            assertTrue(failure.message.contains("doesn't speak MCP"))
        }
    }

    @Test
    fun testInitializeMalformedResultIsProtocolFailure() {
        runBlocking {
            val audioFile = tempAudioFile()
            // A success-shaped initialize reply whose result is
            // not an MCP initialize result (numeric/null
            // protocolVersion, non-object capabilities or
            // serverInfo, non-string serverInfo name/version,
            // non-object inner capability, non-boolean listChanged)
            // previously opened the session anyway and only
            // failed later, opaquely, on the first real call.
            val malformedResults =
                listOf(
                    """{"protocolVersion":20250326}""",
                    """{"protocolVersion":null}""",
                    """{"capabilities":"tools"}""",
                    """{"serverInfo":"test"}""",
                    """{"serverInfo":{"name":7}}""",
                    """{"serverInfo":{"version":0}}""",
                    """{"capabilities":{"tools":true}}""",
                    """{"capabilities":{"tools":{"listChanged":"yes"}}}""",
                    """{"instructions":7}""",
                    """{"serverInfo":{"icons":[{"theme":"blue"}]}}""",
                )
            for (result in malformedResults) {
                val body = """{"jsonrpc":"2.0","id":1,"result":$result}"""
                val transport =
                    FakeMcpTransport { request ->
                        when {
                            request.body.contains("\"method\":\"initialize\"") ->
                                McpHttpResponse(200, emptyMap(), body)
                            request.body.contains("notifications/initialized") ->
                                McpHttpResponse(200, emptyMap(), "")
                            else -> transcribeSuccessResponse()
                        }
                    }
                val outcome = McpClient(transport, config).transcribeAudioFile(audioFile, "audio/mp4", null)
                val failure = (outcome as TranscribeOutcome.Failure).failure as McpFailure.Protocol
                assertTrue(failure.message.contains("doesn't speak MCP"))
                assertEquals(1, transport.requests.size)
            }
        }
    }

    @Test
    fun testToolsCallNon2xxIsServerError() {
        runBlocking {
            val transport =
                FakeMcpTransport { request ->
                    if (request.body.contains("\"method\":\"initialize\"")) initializeResponse() else McpHttpResponse(500, emptyMap(), "boom")
                }
            val outcome = McpClient(transport, config).transcribeAudioFile(tempAudioFile(), "audio/mp4", null)
            assertEquals(TranscribeOutcome.Failure(McpFailure.ServerError(500)), outcome)
        }
    }

    @Test
    fun testToolIsErrorBecomesToolError() {
        runBlocking {
            val errorBody =
                """{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","text":"audio too quiet"}],"isError":true}}"""
            val transport =
                FakeMcpTransport { request ->
                    when {
                        request.body.contains("\"method\":\"initialize\"") -> initializeResponse()
                        request.body.contains("notifications/initialized") -> McpHttpResponse(200, emptyMap(), "")
                        else -> McpHttpResponse(200, emptyMap(), errorBody)
                    }
                }
            val outcome = McpClient(transport, config).transcribeAudioFile(tempAudioFile(), "audio/mp4", null)
            assertEquals(TranscribeOutcome.Failure(McpFailure.ToolError("audio too quiet")), outcome)
        }
    }

    @Test
    fun testMethodNotFoundExplainsTheServer() {
        runBlocking {
            val errorBody = """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"Method not found"}}"""
            val transport =
                FakeMcpTransport { request ->
                    when {
                        request.body.contains("\"method\":\"initialize\"") -> initializeResponse()
                        request.body.contains("notifications/initialized") -> McpHttpResponse(200, emptyMap(), "")
                        else -> McpHttpResponse(200, emptyMap(), errorBody)
                    }
                }
            val outcome = McpClient(transport, config).transcribeAudioFile(tempAudioFile(), "audio/mp4", null)
            val failure = (outcome as TranscribeOutcome.Failure).failure as McpFailure.ToolError
            assertTrue(failure.text.contains("transcribe_audio"))
        }
    }

    @Test
    fun testNotificationFailureDoesNotFailTheCall() {
        runBlocking {
            val transport =
                FakeMcpTransport { request ->
                    when {
                        request.body.contains("\"method\":\"initialize\"") -> initializeResponse()
                        request.body.contains("notifications/initialized") -> McpHttpResponse(400, emptyMap(), "nope")
                        else -> transcribeSuccessResponse("still works")
                    }
                }
            val outcome = McpClient(transport, config).transcribeAudioFile(tempAudioFile(), "audio/mp4", null)
            assertEquals("still works", (outcome as TranscribeOutcome.Success).result.transcript)
        }
    }

    @Test
    fun testSseResponseBodyIsParsed() {
        runBlocking {
            val sseBody =
                "event: message\n" +
                    "data: {\"jsonrpc\":\"2.0\",\"id\":2,\"result\":{\"content\":[{\"type\":\"text\"," +
                    "\"text\":\"{\\\"transcript\\\":\\\"via sse\\\",\\\"language\\\":\\\"en\\\"}\"}]}}\n" +
                    "\ndata: [DONE]\n\n"
            val transport =
                FakeMcpTransport { request ->
                    when {
                        request.body.contains("\"method\":\"initialize\"") -> initializeResponse()
                        request.body.contains("notifications/initialized") -> McpHttpResponse(200, emptyMap(), "")
                        else -> McpHttpResponse(200, mapOf("Content-Type" to "text/event-stream"), sseBody)
                    }
                }
            val outcome = McpClient(transport, config).transcribeAudioFile(tempAudioFile(), "audio/mp4", null)
            assertEquals("via sse", (outcome as TranscribeOutcome.Success).result.transcript)
        }
    }

    @Test
    fun testTransportIOExceptionIsUnreachable() {
        runBlocking {
            val transport = FakeMcpTransport { throw java.io.IOException("down") }
            val outcome = McpClient(transport, config).transcribeAudioFile(tempAudioFile(), "audio/mp4", null)
            assertEquals(TranscribeOutcome.Failure(McpFailure.Unreachable), outcome)
        }
    }

    @Test
    fun testSpeakTextRoundTripReturnsAudio() {
        runBlocking {
            val audio = byteArrayOf(0x52, 0x49, 0x46, 0x46)
            val transport =
                FakeMcpTransport { request ->
                    when {
                        request.body.contains("\"method\":\"initialize\"") -> initializeResponse()
                        request.body.contains("notifications/initialized") -> McpHttpResponse(200, emptyMap(), "")
                        else -> speakSuccessResponse(audio, 1.5)
                    }
                }
            val outputFile = tempOutputFile()
            val outcome = McpClient(transport, config).speakTextToFile("hello world", outputFile)
            val success = outcome as TtsFileOutcome.Success
            assertEquals(audio.toList(), outputFile.readBytes().toList())
            assertEquals("audio/wav", success.result.mimeType)
            assertEquals(1.5, success.result.durationSeconds!!, 0.001)

            assertEquals(3, transport.requests.size)
            assertTrue(transport.requests[2].body.contains("speak_text"))
            assertTrue(transport.requests[2].body.contains("\"text\":\"hello world\""))
            assertTrue(transport.requests[2].body.contains("\"language\":\"en\""))
            assertEquals("https://example.com/mcp", transport.requests[0].url)
        }
    }

    @Test
    fun testSpeakTextMethodNotFoundExplainsTheServer() {
        runBlocking {
            val errorBody = """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"Method not found"}}"""
            val transport =
                FakeMcpTransport { request ->
                    when {
                        request.body.contains("\"method\":\"initialize\"") -> initializeResponse()
                        request.body.contains("notifications/initialized") -> McpHttpResponse(200, emptyMap(), "")
                        else -> McpHttpResponse(200, emptyMap(), errorBody)
                    }
                }
            val outcome = McpClient(transport, config).speakTextToFile("hello", tempOutputFile())
            val failure = (outcome as TtsFileOutcome.Failure).failure as McpFailure.ToolError
            assertTrue(failure.text.contains("speak_text"))
        }
    }

    @Test
    fun testSpeakTextNotConfiguredShortCircuits() {
        runBlocking {
            val transport = successTransport()
            val outcome = McpClient(transport, config.copy(enabled = false)).speakTextToFile("hello", tempOutputFile())
            assertEquals(TtsFileOutcome.Failure(McpFailure.NotConfigured), outcome)
            assertTrue(transport.requests.isEmpty())
        }
    }

    @Test
    fun testSpeakTextTransportIOExceptionIsUnreachable() {
        runBlocking {
            val transport = FakeMcpTransport { throw java.io.IOException("down") }
            val outcome = McpClient(transport, config).speakTextToFile("hello", tempOutputFile())
            assertEquals(TtsFileOutcome.Failure(McpFailure.Unreachable), outcome)
        }
    }

    @Test
    fun testSpeakTextToolIsErrorBecomesToolError() {
        runBlocking {
            val errorBody =
                """{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","text":"synthesis failed"}],"isError":true}}"""
            val transport =
                FakeMcpTransport { request ->
                    when {
                        request.body.contains("\"method\":\"initialize\"") -> initializeResponse()
                        request.body.contains("notifications/initialized") -> McpHttpResponse(200, emptyMap(), "")
                        else -> McpHttpResponse(200, emptyMap(), errorBody)
                    }
                }
            val outcome = McpClient(transport, config).speakTextToFile("hello", tempOutputFile())
            assertEquals(TtsFileOutcome.Failure(McpFailure.ToolError("synthesis failed")), outcome)
        }
    }

    @Test
    fun testDescribeImageRoundTripReturnsDescription() {
        runBlocking {
            val image = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())
            val transport =
                FakeMcpTransport { request ->
                    when {
                        request.body.contains("\"method\":\"initialize\"") -> initializeResponse()
                        request.body.contains("notifications/initialized") -> McpHttpResponse(200, emptyMap(), "")
                        else -> describeSuccessResponse("a red house under a yellow sun")
                    }
                }
            val outcome = McpClient(transport, config).describeImage(image, "image/jpeg")
            val success = outcome as VisionOutcome.Success
            assertEquals("a red house under a yellow sun", success.result.description)

            assertEquals(3, transport.requests.size)
            assertTrue(transport.requests[2].body.contains("describe_image"))
            assertTrue(transport.requests[2].body.contains("\"mime_type\":\"image/jpeg\""))
            assertEquals("https://example.com/mcp", transport.requests[0].url)
        }
    }

    @Test
    fun testDescribeImageMethodNotFoundExplainsTheServer() {
        runBlocking {
            val errorBody = """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"Method not found"}}"""
            val transport =
                FakeMcpTransport { request ->
                    when {
                        request.body.contains("\"method\":\"initialize\"") -> initializeResponse()
                        request.body.contains("notifications/initialized") -> McpHttpResponse(200, emptyMap(), "")
                        else -> McpHttpResponse(200, emptyMap(), errorBody)
                    }
                }
            val outcome = McpClient(transport, config).describeImage(byteArrayOf(1, 2, 3), "image/jpeg")
            val failure = (outcome as VisionOutcome.Failure).failure as McpFailure.ToolError
            assertTrue(failure.text.contains("describe_image"))
        }
    }

    @Test
    fun testDescribeImageNotConfiguredShortCircuits() {
        runBlocking {
            val transport = successTransport()
            val outcome = McpClient(transport, config.copy(enabled = false)).describeImage(byteArrayOf(1, 2, 3), "image/jpeg")
            assertEquals(VisionOutcome.Failure(McpFailure.NotConfigured), outcome)
            assertTrue(transport.requests.isEmpty())
        }
    }

    @Test
    fun testDescribeImageToolIsErrorBecomesToolError() {
        runBlocking {
            val errorBody =
                """{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","text":"image description is not set up on this server yet"}],"isError":true}}"""
            val transport =
                FakeMcpTransport { request ->
                    when {
                        request.body.contains("\"method\":\"initialize\"") -> initializeResponse()
                        request.body.contains("notifications/initialized") -> McpHttpResponse(200, emptyMap(), "")
                        else -> McpHttpResponse(200, emptyMap(), errorBody)
                    }
                }
            val outcome = McpClient(transport, config).describeImage(byteArrayOf(1, 2, 3), "image/jpeg")
            assertEquals(VisionOutcome.Failure(McpFailure.ToolError("image description is not set up on this server yet")), outcome)
        }
    }

    @Test
    fun testTranslateTextRoundTripReturnsTranslation() {
        runBlocking {
            val transport =
                FakeMcpTransport { request ->
                    when {
                        request.body.contains("\"method\":\"initialize\"") -> initializeResponse()
                        request.body.contains("notifications/initialized") -> McpHttpResponse(200, emptyMap(), "")
                        else -> translateSuccessResponse("Hello, how are you?", "es")
                    }
                }
            val outcome = McpClient(transport, config).translateText("Hola, ¿cómo estás?")
            val success = outcome as TranslationOutcome.Success
            assertEquals("Hello, how are you?", success.result.translation)
            assertEquals("es", success.result.sourceLanguage)

            assertEquals(3, transport.requests.size)
            assertTrue(transport.requests[2].body.contains("translate_text"))
            assertTrue(transport.requests[2].body.contains("\"target_language\":\"en\""))
            assertEquals("https://example.com/mcp", transport.requests[0].url)
        }
    }

    @Test
    fun testTranslateTextMethodNotFoundExplainsTheServer() {
        runBlocking {
            val errorBody = """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"Method not found"}}"""
            val transport =
                FakeMcpTransport { request ->
                    when {
                        request.body.contains("\"method\":\"initialize\"") -> initializeResponse()
                        request.body.contains("notifications/initialized") -> McpHttpResponse(200, emptyMap(), "")
                        else -> McpHttpResponse(200, emptyMap(), errorBody)
                    }
                }
            val outcome = McpClient(transport, config).translateText("hola")
            val failure = (outcome as TranslationOutcome.Failure).failure as McpFailure.ToolError
            assertTrue(failure.text.contains("translate_text"))
        }
    }

    @Test
    fun testTranslateTextNotConfiguredShortCircuits() {
        runBlocking {
            val transport = successTransport()
            val outcome = McpClient(transport, config.copy(enabled = false)).translateText("hola")
            assertEquals(TranslationOutcome.Failure(McpFailure.NotConfigured), outcome)
            assertTrue(transport.requests.isEmpty())
        }
    }

    @Test
    fun testTranslateTextToolIsErrorBecomesToolError() {
        runBlocking {
            val errorBody =
                """{"jsonrpc":"2.0","id":2,"result":{"content":[{"type":"text","text":"translation isn't set up on this server yet"}],"isError":true}}"""
            val transport =
                FakeMcpTransport { request ->
                    when {
                        request.body.contains("\"method\":\"initialize\"") -> initializeResponse()
                        request.body.contains("notifications/initialized") -> McpHttpResponse(200, emptyMap(), "")
                        else -> McpHttpResponse(200, emptyMap(), errorBody)
                    }
                }
            val outcome = McpClient(transport, config).translateText("hola")
            assertEquals(TranslationOutcome.Failure(McpFailure.ToolError("translation isn't set up on this server yet")), outcome)
        }
    }

    @Test
    fun testSummarizeTextRoundTrip() {
        runBlocking {
            val transport =
                FakeMcpTransport { request ->
                    when {
                        request.body.contains("\"method\":\"initialize\"") -> initializeResponse()
                        request.body.contains("notifications/initialized") -> McpHttpResponse(200, emptyMap(), "")
                        else -> summarizeSuccessResponse("TeleFlip is a keypad Telegram client.")
                    }
                }
            val outcome = McpClient(transport, config).summarizeText("A long message about TeleFlip.")
            val success = outcome as SummarizeOutcome.Success
            assertEquals("TeleFlip is a keypad Telegram client.", success.result.summary)

            assertEquals(3, transport.requests.size)
            assertTrue(transport.requests[0].body.contains("\"method\":\"initialize\""))
            assertTrue(transport.requests[1].body.contains("notifications/initialized"))
            assertTrue(transport.requests[2].body.contains("summarize_text"))
            assertEquals("sess-1", transport.requests[1].headers["Mcp-Session-Id"])
            assertEquals("sess-1", transport.requests[2].headers["Mcp-Session-Id"])
            assertEquals("https://example.com/mcp", transport.requests[0].url)
        }
    }

    @Test
    fun testSummarizeTextNotConfiguredShortCircuits() {
        runBlocking {
            val transport = successTransport()
            val outcome = McpClient(transport, config.copy(enabled = false)).summarizeText("a message")
            assertEquals(SummarizeOutcome.Failure(McpFailure.NotConfigured), outcome)
            assertTrue(transport.requests.isEmpty())
        }
    }

    @Test
    fun testSummarizeTextMethodNotFoundExplainsTheServer() {
        runBlocking {
            val errorBody = """{"jsonrpc":"2.0","id":2,"error":{"code":-32601,"message":"Method not found"}}"""
            val transport =
                FakeMcpTransport { request ->
                    when {
                        request.body.contains("\"method\":\"initialize\"") -> initializeResponse()
                        request.body.contains("notifications/initialized") -> McpHttpResponse(200, emptyMap(), "")
                        else -> McpHttpResponse(200, emptyMap(), errorBody)
                    }
                }
            val outcome = McpClient(transport, config).summarizeText("a message")
            val failure = (outcome as SummarizeOutcome.Failure).failure as McpFailure.ToolError
            assertTrue(failure.text.contains("summarize_text"))
        }
    }
}

private fun tempAudioFile(content: String = "x"): File =
    File.createTempFile("mcp_test_audio", ".m4a").apply {
        deleteOnExit()
        writeBytes(content.toByteArray())
    }

private fun tempOutputFile(): File = File.createTempFile("mcp_test_tts", ".wav").apply { deleteOnExit() }
