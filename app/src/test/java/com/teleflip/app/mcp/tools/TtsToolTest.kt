package com.teleflip.app.mcp.tools

import com.teleflip.app.mcp.FakeMcpTransport
import com.teleflip.app.mcp.McpClient
import com.teleflip.app.mcp.McpConfig
import com.teleflip.app.mcp.McpFailure
import com.teleflip.app.mcp.McpHttpResponse
import com.teleflip.app.mcp.McpTtsHelper
import com.teleflip.app.mcp.TtsFileOutcome
import com.teleflip.app.mcp.TtsOutcome
import com.teleflip.app.mcp.initializeResponse
import com.teleflip.app.mcp.speakSuccessResponse
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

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

    @Test
    fun testSpeakTextToFileBlankAndTooLongGuards() {
        runBlocking {
            val transport = FakeMcpTransport { throw IllegalStateException("must not be called") }
            val target = File.createTempFile("tts_guard", ".wav").apply { delete() }
            assertEquals(
                TtsFileOutcome.Failure(McpFailure.ToolError("Nothing to read aloud")),
                speakTextToFile(McpClient(transport, config), "   ", target),
            )
            assertEquals(
                TtsFileOutcome.Failure(McpFailure.ToolError("Message too long to read aloud")),
                speakTextToFile(McpClient(transport, config), "x".repeat(McpTtsHelper.MAX_TTS_CHARS + 1), target),
            )
            assertFalse(target.exists())
        }
    }

    @Test
    fun testSpeakTextToFileWritesDecodedAudioToDisk() {
        runBlocking {
            val audio = byteArrayOf(0x52, 0x49, 0x46, 0x46, 0x01, 0x02, 0x03)
            val transport =
                FakeMcpTransport { request ->
                    when {
                        request.body.contains("\"method\":\"initialize\"") -> initializeResponse()
                        request.body.contains("notifications/initialized") -> McpHttpResponse(200, emptyMap(), "")
                        else -> speakSuccessResponse(audio, 2.25)
                    }
                }
            val target = File.createTempFile("tts_ok", ".wav").apply { deleteOnExit() }
            val outcome = speakTextToFile(McpClient(transport, config), "hello", target)
            val success = outcome as TtsFileOutcome.Success
            assertEquals(target, success.result.file)
            assertEquals("audio/wav", success.result.mimeType)
            assertEquals(2.25, success.result.durationSeconds!!, 0.001)
            assertEquals(audio.size.toLong(), success.result.bytesWritten)
            assertArrayEquals(audio, target.readBytes())
        }
    }

    @Test
    fun testSpeakTextToFileTransportFailureCleansUpTargetFile() {
        runBlocking {
            val transport = FakeMcpTransport { throw java.io.IOException("down") }
            val target = File.createTempFile("tts_fail", ".wav").apply { delete() }
            val outcome = speakTextToFile(McpClient(transport, config), "hello", target)
            assertEquals(TtsFileOutcome.Failure(McpFailure.Unreachable), outcome)
            assertFalse(target.exists())
        }
    }
}
