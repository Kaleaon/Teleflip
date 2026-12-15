package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BrowserScreenshotTest {
    @Test
    fun testTitleNamesTheScreenshot() {
        assertEquals(
            "Example Domain.png",
            BrowserScreenshot.fileName("Example Domain", "https://example.com/"),
        )
        assertEquals(
            "a b c.png",
            BrowserScreenshot.fileName("a/b:  c?", "https://example.com/page"),
        )
    }

    @Test
    fun testHostNamesTheScreenshotWhenTitleIsUnusable() {
        assertEquals(
            "example.com.png",
            BrowserScreenshot.fileName(null, "https://example.com/page"),
        )
        assertEquals(
            "example.com.png",
            BrowserScreenshot.fileName("  ///  ", "http://example.com/"),
        )
    }

    @Test
    fun testNonWebPagesCannotBeCaptured() {
        assertNull(BrowserScreenshot.fileName("Blank", "about:blank"))
        assertNull(BrowserScreenshot.fileName("No host", "https://"))
        assertNull(BrowserScreenshot.fileName("Bare", "example.com"))
        assertNull(BrowserScreenshot.fileName(null, null))
    }

    @Test
    fun testUniqueFileNameKeepsBothScreenshots() {
        assertEquals(
            "Page.png",
            BrowserScreenshot.uniqueFileName("Page.png", emptySet()),
        )
        assertEquals(
            "Page (1).png",
            BrowserScreenshot.uniqueFileName("Page.png", setOf("Page.png")),
        )
        assertEquals(
            "Page (2).png",
            BrowserScreenshot.uniqueFileName("Page.png", setOf("Page.png", "Page (1).png")),
        )
    }
}
