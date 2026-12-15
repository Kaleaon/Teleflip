package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserHomepageTest {
    @Test
    fun testWebPagesQualify() {
        assertEquals("https://example.com/", BrowserHomepage.sanitize("https://example.com/"))
        assertEquals("http://example.com/page", BrowserHomepage.sanitize(" http://example.com/page "))
    }

    @Test
    fun testNonWebPagesDoNotQualify() {
        assertNull(BrowserHomepage.sanitize(null))
        assertNull(BrowserHomepage.sanitize(""))
        assertNull(BrowserHomepage.sanitize("about:blank"))
        assertNull(BrowserHomepage.sanitize("https://"))
        assertNull(BrowserHomepage.sanitize("example.com"))
    }

    @Test
    fun testIsCurrentPageIgnoresTrailingSlash() {
        assertTrue(BrowserHomepage.isCurrentPage("https://example.com/", "https://example.com"))
        assertFalse(BrowserHomepage.isCurrentPage("https://example.com/other", "https://example.com"))
        assertFalse(BrowserHomepage.isCurrentPage("https://example.com/", null))
    }
}
