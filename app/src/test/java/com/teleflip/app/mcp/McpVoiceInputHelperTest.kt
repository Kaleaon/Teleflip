package com.teleflip.app.mcp

import com.teleflip.app.mcp.McpVoiceInputHelper.InsertPlan
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class McpVoiceInputHelperTest {
    private val config = McpConfig("https://example.com", "", true)

    @Test
    fun testTranscribeClipRoundTripThroughFakeTransport() {
        runBlocking {
            val file = File.createTempFile("voice_test", ".m4a")
            file.deleteOnExit()
            file.writeBytes("fake-audio".toByteArray())
            val transport = successTransport("dictated words")
            val outcome = McpVoiceInputHelper.transcribeClip(McpClient(transport, config), file)
            assertEquals("dictated words", (outcome as TranscribeOutcome.Success).result.transcript)
        }
    }

    @Test
    fun testTranscribeClipErrorNeverThrows() {
        runBlocking {
            val file = File.createTempFile("voice_test", ".m4a")
            file.deleteOnExit()
            file.writeBytes("fake-audio".toByteArray())
            val transport =
                FakeMcpTransport { request ->
                    when {
                        request.body.contains("\\\"method\\\":\\\"initialize\\\"") -> initializeResponse()
                        request.body.contains("notifications/initialized") -> McpHttpResponse(200, emptyMap(), "")
                        else -> McpHttpResponse(500, emptyMap(), "boom")
                    }
                }
            val outcome = McpVoiceInputHelper.transcribeClip(McpClient(transport, config), file)
            assertTrue(outcome is TranscribeOutcome.Failure)
        }
    }

    @Test
    fun testPlanInsertEmptyComposeNoLeadingSpace() {
        assertEquals(InsertPlan("hello", 5), McpVoiceInputHelper.planInsert("", 0, 0, "hello"))
    }

    @Test
    fun testPlanInsertPrependsOneSpaceAfterLetter() {
        assertEquals(InsertPlan(" world", 11), McpVoiceInputHelper.planInsert("hello", 5, 5, "world"))
    }

    @Test
    fun testPlanInsertNoSpaceWhenExistingEndsInSpace() {
        assertEquals(InsertPlan("world", 11), McpVoiceInputHelper.planInsert("hello ", 6, 6, "world"))
    }

    @Test
    fun testPlanInsertNoSpaceWhenExistingEndsInNewline() {
        assertEquals(InsertPlan("world", 8), McpVoiceInputHelper.planInsert("hi\n", 3, 3, "world"))
    }

    @Test
    fun testPlanInsertNoSpaceWhenTranscriptStartsWithSpace() {
        assertEquals(InsertPlan(" world", 11), McpVoiceInputHelper.planInsert("hello", 5, 5, " world"))
    }

    @Test
    fun testPlanInsertMidTextUsesCharBeforeCursor() {
        // Cursor after "hello" in "hello world": a space is prepended before the word.
        assertEquals(InsertPlan(" dear", 10), McpVoiceInputHelper.planInsert("hello world", 5, 5, "dear"))
        // Cursor after "hell" with no space before it: a space is prepended.
        assertEquals(InsertPlan(" dear", 9), McpVoiceInputHelper.planInsert("hell world", 4, 4, "dear"))
    }

    @Test
    fun testPlanInsertSelectionReplaceUsesSelectionMinimum() {
        // "hello world", selection covering " world" (5..11): replace with " there".
        assertEquals(InsertPlan(" there", 11), McpVoiceInputHelper.planInsert("hello world", 5, 11, "there"))
        // Reversed selection (end before start) plans from the same anchor.
        assertEquals(InsertPlan(" there", 11), McpVoiceInputHelper.planInsert("hello world", 11, 5, "there"))
    }

    @Test
    fun testPlanInsertBlankTranscriptIsNoOp() {
        assertEquals(InsertPlan("", 5), McpVoiceInputHelper.planInsert("hello", 5, 5, "   "))
        assertEquals(InsertPlan("", 0), McpVoiceInputHelper.planInsert("", 0, 0, ""))
    }

    @Test
    fun testPlanInsertNoSelectionAppendsAtEnd() {
        assertEquals(InsertPlan(" world", 11), McpVoiceInputHelper.planInsert("hello", -1, -1, "world"))
    }

    @Test
    fun testPlanInsertCursorBeyondEndIsClamped() {
        assertEquals(InsertPlan(" world", 11), McpVoiceInputHelper.planInsert("hello", 99, 99, "world"))
    }
}
