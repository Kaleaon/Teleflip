package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BrowserSharePageTest {
    @Test
    fun testWebPagesAreShareable() {
        assertEquals(
            "https://en.wikipedia.org/wiki/Cat",
            BrowserSharePage.shareableUrl("https://en.wikipedia.org/wiki/Cat"),
        )
        assertEquals(
            "http://example.com:8080/a?b=1",
            BrowserSharePage.shareableUrl("  http://example.com:8080/a?b=1  "),
        )
    }

    @Test
    fun testNonWebPagesReturnNull() {
        assertNull(BrowserSharePage.shareableUrl(null))
        assertNull(BrowserSharePage.shareableUrl(""))
        assertNull(BrowserSharePage.shareableUrl("about:blank"))
        assertNull(BrowserSharePage.shareableUrl("https://"))
        assertNull(BrowserSharePage.shareableUrl("example.com/page"))
        assertNull(BrowserSharePage.shareableUrl("file:///sdcard/page.html"))
    }

    @Test
    fun testShareTextCarriesTitleAboveLink() {
        assertEquals(
            "Cat\nhttps://en.wikipedia.org/wiki/Cat",
            BrowserSharePage.shareText(" Cat ", "https://en.wikipedia.org/wiki/Cat"),
        )
        assertEquals(
            "https://example.com/",
            BrowserSharePage.shareText(null, "https://example.com/"),
        )
        assertEquals(
            "https://example.com/",
            BrowserSharePage.shareText("https://example.com/", "https://example.com/"),
        )
    }

    @Test
    fun testShareSubjectFallsBackToLink() {
        assertEquals("Cat", BrowserSharePage.shareSubject("Cat", "https://example.com/"))
        assertEquals(
            "https://example.com/",
            BrowserSharePage.shareSubject("  ", "https://example.com/"),
        )
    }
}
