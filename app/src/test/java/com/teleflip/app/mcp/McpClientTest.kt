package com.teleflip.app.mcp

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class McpClientTest {
    private val config = McpConfig("https://example.com", "token-1", true)

    @Test
    fun testRoundTripReturnsTranscript() {
        runBlocking {
            val transport = successTransport("hello world")
            val outcome = McpClient(transport, config).transcribeAudio("fake-audio".toByteArray(), "audio/mp4", "en")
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
            val transport = successTransport()
            McpClient(transport, config).transcribeAudio("x".toByteArray(), "audio/mp4", null)
            assertFalse(transport.requests[0].headers.containsKey("Mcp-Session-Id"))
            assertEquals("sess-1", transport.requests[1].headers["Mcp-Session-Id"])
            assertEquals("sess-1", transport.requests[2].headers["Mcp-Session-Id"])
        }
    }

    @Test
    fun testBearerTokenSentOnlyWhenNonBlank() {
        runBlocking {
            val withToken = successTransport()
            McpClient(withToken, config).transcribeAudio("x".toByteArray(), "audio/mp4", null)
            assertEquals("Bearer token-1", withToken.requests[0].headers["Authorization"])

            val withoutToken = successTransport()
            McpClient(withoutToken, config.copy(bearerToken = "")).transcribeAudio("x".toByteArray(), "audio/mp4", null)
            assertFalse(withoutToken.requests[0].headers.containsKey("Authorization"))
        }
    }

    @Test
    fun testNotConfiguredShortCircuits() {
        runBlocking {
            val transport = successTransport()
            val outcome = McpClient(transport, config.copy(enabled = false)).transcribeAudio("x".toByteArray(), "audio/mp4", null)
            assertEquals(TranscribeOutcome.Failure(McpFailure.NotConfigured), outcome)
            assertTrue(transport.requests.isEmpty())
        }
    }

    @Test
    fun testInitializeNon2xxIsProtocolFailure() {
        runBlocking {
            val transport = FakeMcpTransport { McpHttpResponse(404, emptyMap(), "not found") }
            val outcome = McpClient(transport, config).transcribeAudio("x".toByteArray(), "audio/mp4", null)
            val failure = (outcome as TranscribeOutcome.Failure).failure as McpFailure.Protocol
            assertTrue(failure.message.contains("doesn't speak MCP"))
        }
    }

    @Test
    fun testToolsCallNon2xxIsServerError() {
        runBlocking {
            val transport =
                FakeMcpTransport { request ->
                    if (request.body.contains("\"method\":\"initialize\"")) initializeResponse() else McpHttpResponse(500, emptyMap(), "boom")
                }
            val outcome = McpClient(transport, config).transcribeAudio("x".toByteArray(), "audio/mp4", null)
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
            val outcome = McpClient(transport, config).transcribeAudio("x".toByteArray(), "audio/mp4", null)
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
            val outcome = McpClient(transport, config).transcribeAudio("x".toByteArray(), "audio/mp4", null)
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
            val outcome = McpClient(transport, config).transcribeAudio("x".toByteArray(), "audio/mp4", null)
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
            val outcome = McpClient(transport, config).transcribeAudio("x".toByteArray(), "audio/mp4", null)
            assertEquals("via sse", (outcome as TranscribeOutcome.Success).result.transcript)
        }
    }

    @Test
    fun testTransportIOExceptionIsUnreachable() {
        runBlocking {
            val transport = FakeMcpTransport { throw java.io.IOException("down") }
            val outcome = McpClient(transport, config).transcribeAudio("x".toByteArray(), "audio/mp4", null)
            assertEquals(TranscribeOutcome.Failure(McpFailure.Unreachable), outcome)
        }
    }
}
