package com.teleflip.app.mcp.tools

import com.teleflip.app.mcp.FakeMcpTransport
import com.teleflip.app.mcp.McpClient
import com.teleflip.app.mcp.McpConfig
import com.teleflip.app.mcp.McpFailure
import com.teleflip.app.mcp.McpHttpResponse
import com.teleflip.app.mcp.McpTtsHelper
import com.teleflip.app.mcp.TtsOutcome
import com.teleflip.app.mcp.initializeResponse
import com.teleflip.app.mcp.speakSuccessResponse
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TtsToolTest {
    private val config = McpConfig("https://example.com", "token-1", true)

    @Test
    fun testBlankTextIsToolError() {
        runBlocking {
            val transport = FakeMcpTransport { throw IllegalStateException("must not be called") }
            val outcome = speakText(McpClient(transport, config), "   ")
            assertEquals(TtsOutcome.Failure(McpFailure.ToolError("Nothing to read aloud")), outcome)
        }
    }

    @Test
    fun testTooLongTextIsToolError() {
        runBlocking {
            val transport = FakeMcpTransport { throw IllegalStateException("must not be called") }
            val outcome = speakText(McpClient(transport, config), "x".repeat(McpTtsHelper.MAX_TTS_CHARS + 1))
            assertEquals(TtsOutcome.Failure(McpFailure.ToolError("Message too long to read aloud")), outcome)
        }
    }

    @Test
    fun testSuccessReturnsAudioBytes() {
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
            val outcome = speakText(McpClient(transport, config), "hello")
            val success = outcome as TtsOutcome.Success
            assertEquals(audio.toList(), success.result.audioBytes.toList())
        }
    }

    @Test
    fun testNeverThrowsOnTransportFailure() {
        runBlocking {
            val transport = FakeMcpTransport { throw java.io.IOException("down") }
            val outcome = speakText(McpClient(transport, config), "hello")
            assertTrue(outcome is TtsOutcome.Failure)
        }
    }
}
