package com.teleflip.app.mcp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McpSummarizeHelperTest {
    @Test
    fun testTextWinsOverCaption() {
        assertEquals("long message", McpSummarizeHelper.selectSummarizableText("long message", "caption"))
    }

    @Test
    fun testCaptionFallbackWhenTextBlank() {
        assertEquals("caption", McpSummarizeHelper.selectSummarizableText("", "caption"))
        assertEquals("caption", McpSummarizeHelper.selectSummarizableText("   ", "caption"))
    }

    @Test
    fun testBlankBothReturnsNull() {
        assertNull(McpSummarizeHelper.selectSummarizableText("", ""))
        assertNull(McpSummarizeHelper.selectSummarizableText("   ", "  "))
    }

    @Test
    fun testReturnedTextIsTrimmed() {
        assertEquals("long message", McpSummarizeHelper.selectSummarizableText("  long message  ", "caption"))
        assertEquals("caption", McpSummarizeHelper.selectSummarizableText("", "  caption\n"))
    }

    @Test
    fun testLengthBoundary() {
        assertFalse(McpSummarizeHelper.isTooLong("x".repeat(McpSummarizeHelper.MAX_SUMMARIZE_CHARS)))
        assertTrue(McpSummarizeHelper.isTooLong("x".repeat(McpSummarizeHelper.MAX_SUMMARIZE_CHARS + 1)))
    }
}
