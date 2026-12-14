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
    fun testSearchTextUsesChosenEngine() {
        assertEquals(
            "https://www.google.com/search?q=hello+world",
            BrowserUrl.normalize("hello world", BrowserSearchEngine.GOOGLE),
        )
        assertEquals(
            "https://www.bing.com/search?q=teleflip",
            BrowserUrl.normalize("teleflip", BrowserSearchEngine.BING),
        )
        assertEquals(
            "https://search.brave.com/search?q=teleflip",
            BrowserUrl.normalize("teleflip", BrowserSearchEngine.BRAVE),
        )
    }

    @Test
    fun testChosenEngineDoesNotAffectHosts() {
        assertEquals(
            "https://example.com",
            BrowserUrl.normalize("example.com", BrowserSearchEngine.GOOGLE),
        )
    }

    @Test
    fun testUnknownEngineIdFallsBackToDuckDuckGo() {
        assertEquals(BrowserSearchEngine.DUCKDUCKGO, BrowserSearchEngine.fromId(null))
        assertEquals(BrowserSearchEngine.DUCKDUCKGO, BrowserSearchEngine.fromId("altavista"))
        assertEquals(BrowserSearchEngine.BING, BrowserSearchEngine.fromId("bing"))
    }

    @Test
    fun testSingleWordWithoutDotBecomesSearchUrl() {
        assertEquals(
            "https://duckduckgo.com/?q=teleflip",
            BrowserUrl.normalize("teleflip"),
        )
    }
}
