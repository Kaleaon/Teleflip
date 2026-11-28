package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BrowserUrlTest {
    @Test
    fun testBareHostGainsHttpsScheme() {
        assertEquals("https://example.com", BrowserUrl.normalize("example.com"))
    }

    @Test
    fun testHostWithPathGainsHttpsScheme() {
        assertEquals("https://example.com/some/page", BrowserUrl.normalize("example.com/some/page"))
    }

    @Test
    fun testHttpsUrlIsUnchanged() {
        assertEquals("https://example.com", BrowserUrl.normalize("https://example.com"))
    }

    @Test
    fun testHttpUrlIsUnchanged() {
        assertEquals("http://example.com", BrowserUrl.normalize("http://example.com"))
    }

    @Test
    fun testLeadingAndTrailingSpacesAreTrimmed() {
        assertEquals("https://example.com", BrowserUrl.normalize("  example.com  "))
    }

    @Test
    fun testBlankInputReturnsNull() {
        assertNull(BrowserUrl.normalize(""))
        assertNull(BrowserUrl.normalize("   "))
    }

    @Test
    fun testBareSearchTextBecomesSearchUrl() {
        assertEquals(
            "https://duckduckgo.com/?q=hello+world",
            BrowserUrl.normalize("hello world"),
        )
    }

    @Test
    fun testSingleWordWithoutDotBecomesSearchUrl() {
        assertEquals(
            "https://duckduckgo.com/?q=teleflip",
            BrowserUrl.normalize("teleflip"),
        )
    }
}
