package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BrowserSavePageTest {
    @Test
    fun testTitleNamesTheArchive() {
        assertEquals(
            "Example Domain.mht",
            BrowserSavePage.fileName("Example Domain", "https://example.com/"),
        )
        assertEquals(
            "a b c.mht",
            BrowserSavePage.fileName("a/b:  c?", "https://example.com/page"),
        )
    }

    @Test
    fun testHostNamesTheArchiveWhenTitleIsUnusable() {
        assertEquals(
            "example.com.mht",
            BrowserSavePage.fileName(null, "https://example.com/page"),
        )
        assertEquals(
            "example.com.mht",
            BrowserSavePage.fileName("  ///  ", "http://example.com/"),
        )
    }

    @Test
    fun testNonWebPagesCannotBeSaved() {
        assertNull(BrowserSavePage.fileName("Blank", "about:blank"))
        assertNull(BrowserSavePage.fileName("No host", "https://"))
        assertNull(BrowserSavePage.fileName("Bare", "example.com"))
        assertNull(BrowserSavePage.fileName(null, null))
    }

    @Test
    fun testUniqueFileNameKeepsBothArchives() {
        assertEquals(
            "Page.mht",
            BrowserSavePage.uniqueFileName("Page.mht", emptySet()),
        )
        assertEquals(
            "Page (1).mht",
            BrowserSavePage.uniqueFileName("Page.mht", setOf("Page.mht")),
        )
        assertEquals(
            "Page (2).mht",
            BrowserSavePage.uniqueFileName("Page.mht", setOf("Page.mht", "Page (1).mht")),
        )
    }
}
