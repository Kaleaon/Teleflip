package com.teleflip.app.mcp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McpTtsHelperTest {
    @Test
    fun testTextWinsOverCaption() {
        assertEquals("hello", McpTtsHelper.selectSpeakableText("hello", "caption"))
    }

    @Test
    fun testCaptionFallbackWhenTextBlank() {
        assertEquals("caption", McpTtsHelper.selectSpeakableText("", "caption"))
        assertEquals("caption", McpTtsHelper.selectSpeakableText("   ", "caption"))
    }

    @Test
    fun testBlankBothReturnsNull() {
        assertNull(McpTtsHelper.selectSpeakableText("", ""))
        assertNull(McpTtsHelper.selectSpeakableText("   ", "  "))
    }

    @Test
    fun testReturnedTextIsTrimmed() {
        assertEquals("hello", McpTtsHelper.selectSpeakableText("  hello  ", "caption"))
        assertEquals("caption", McpTtsHelper.selectSpeakableText("", "  caption\n"))
    }

    @Test
    fun testLengthBoundary() {
        assertFalse(McpTtsHelper.isTooLong("x".repeat(McpTtsHelper.MAX_TTS_CHARS)))
        assertTrue(McpTtsHelper.isTooLong("x".repeat(McpTtsHelper.MAX_TTS_CHARS + 1)))
    }
}
