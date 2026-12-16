// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserPageTitleTest {
    @Test
    fun `a reported title is flattened and trimmed`() {
        assertEquals("News of the day", BrowserPageTitle.sanitize("  News\nof\tthe  day "))
        assertEquals("A B", BrowserPageTitle.sanitize("A\u0000B"))
    }

    @Test
    fun `a missing or blank title is empty`() {
        assertEquals("", BrowserPageTitle.sanitize(null))
        assertEquals("", BrowserPageTitle.sanitize(" \n\t "))
    }

    @Test
    fun `a runaway title is capped`() {
        assertEquals(120, BrowserPageTitle.sanitize("x".repeat(200)).length)
    }

    @Test
    fun `a reload of the same address keeps its title`() {
        assertTrue(BrowserPageTitle.keepOnPageStart("https://example.com/a", "https://example.com/a"))
    }

    @Test
    fun `any other page start drops the old title`() {
        assertFalse(BrowserPageTitle.keepOnPageStart("https://example.com/a", "https://example.com/b"))
        assertFalse(BrowserPageTitle.keepOnPageStart("https://example.com/a", "https://other.example/a"))
        assertFalse(BrowserPageTitle.keepOnPageStart(null, "https://example.com/a"))
        assertFalse(BrowserPageTitle.keepOnPageStart("https://example.com/a", null))
        assertFalse(BrowserPageTitle.keepOnPageStart("https://example.com/a", " "))
    }

    @Test
    fun `the title bar prefers the page title`() {
        assertEquals("News", BrowserPageTitle.displayText(" News ", "https://example.com/a"))
    }

    @Test
    fun `a page with no title is named by its site`() {
        assertEquals("example.com", BrowserPageTitle.displayText("", "https://example.com/a"))
        assertEquals("example.com", BrowserPageTitle.displayText(null, "http://user@example.com:8080/a"))
    }

    @Test
    fun `a page with neither title nor usable site shows nothing`() {
        assertEquals("", BrowserPageTitle.displayText("", "about:blank"))
        assertEquals("", BrowserPageTitle.displayText("", "https://localhost/a"))
        assertEquals("", BrowserPageTitle.displayText(null, null))
    }
}
