package com.teleflip.app.mcp

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class McpTranslateHelperTest {
    @Test
    fun testTextWinsOverCaption() {
        assertEquals("hola", McpTranslateHelper.selectTranslatableText("hola", "caption"))
    }

    @Test
    fun testCaptionFallbackWhenTextBlank() {
        assertEquals("caption", McpTranslateHelper.selectTranslatableText("", "caption"))
        assertEquals("caption", McpTranslateHelper.selectTranslatableText("   ", "caption"))
    }

    @Test
    fun testBlankBothReturnsNull() {
        assertNull(McpTranslateHelper.selectTranslatableText("", ""))
        assertNull(McpTranslateHelper.selectTranslatableText("   ", "  "))
    }

    @Test
    fun testReturnedTextIsTrimmed() {
        assertEquals("hola", McpTranslateHelper.selectTranslatableText("  hola  ", "caption"))
        assertEquals("caption", McpTranslateHelper.selectTranslatableText("", "  caption\n"))
    }

    @Test
    fun testLengthBoundary() {
        assertFalse(McpTranslateHelper.isTooLong("x".repeat(McpTranslateHelper.MAX_TRANSLATE_CHARS)))
        assertTrue(McpTranslateHelper.isTooLong("x".repeat(McpTranslateHelper.MAX_TRANSLATE_CHARS + 1)))
    }
}
