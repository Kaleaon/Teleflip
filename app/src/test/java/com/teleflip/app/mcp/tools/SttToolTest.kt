package com.teleflip.app.mcp.tools

import com.teleflip.app.mcp.McpClient
import com.teleflip.app.mcp.McpConfig
import com.teleflip.app.mcp.McpFailure
import com.teleflip.app.mcp.TranscribeOutcome
import com.teleflip.app.mcp.successTransport
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.io.RandomAccessFile

class SttToolTest {
    private val config = McpConfig("https://example.com", "", true)

    @Test
    fun testRoundTripThroughFakeTransport() {
        runBlocking {
            val file = File.createTempFile("voice_test", ".m4a")
            file.deleteOnExit()
            file.writeBytes("fake-audio".toByteArray())
            val transport = successTransport("dictated words")
            val outcome = transcribeAudioFile(McpClient(transport, config), file, "en")
            assertEquals("dictated words", (outcome as TranscribeOutcome.Success).result.transcript)
            assertTrue(transport.requests[2].body.contains("ZmFrZS1hdWRpbw=="))
            assertTrue(transport.requests[2].body.contains("\"mime_type\":\"audio/mp4\""))
        }
    }

    @Test
    fun testMissingFileIsToolError() {
        runBlocking {
            val outcome = transcribeAudioFile(McpClient(successTransport(), config), File("/no/such/voice.m4a"))
            assertEquals(
                TranscribeOutcome.Failure(McpFailure.ToolError("Recording not found — record a clip first")),
                outcome,
            )
        }
    }

    @Test
    fun testOversizedFileIsRefusedBeforeUpload() {
        runBlocking {
            val file = File.createTempFile("voice_big", ".m4a")
            file.deleteOnExit()
            RandomAccessFile(file, "rw").use { it.setLength(MAX_AUDIO_BYTES + 1) }
            assertTrue(isTooLarge(file))
            val transport = successTransport()
            val outcome = transcribeAudioFile(McpClient(transport, config), file)
            assertEquals(
                TranscribeOutcome.Failure(McpFailure.ToolError("Recording too long to send")),
                outcome,
            )
            assertTrue(transport.requests.isEmpty())
        }
    }

    @Test
    fun testSizeGuardBoundary() {
        val file = File.createTempFile("voice_edge", ".m4a")
        file.deleteOnExit()
        RandomAccessFile(file, "rw").use { it.setLength(MAX_AUDIO_BYTES) }
        assertFalse(isTooLarge(file))
        RandomAccessFile(file, "rw").use { it.setLength(MAX_AUDIO_BYTES + 1) }
        assertTrue(isTooLarge(file))
    }
}
