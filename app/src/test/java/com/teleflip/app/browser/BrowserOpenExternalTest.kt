package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BrowserOpenExternalTest {
    @Test
    fun testWebPagesAreOpenable() {
        assertEquals(
            "https://en.wikipedia.org/wiki/Cat",
            BrowserOpenExternal.openableUrl("https://en.wikipedia.org/wiki/Cat"),
        )
        assertEquals(
            "http://example.com:8080/a?b=1",
            BrowserOpenExternal.openableUrl("  http://example.com:8080/a?b=1  "),
        )
    }

    @Test
    fun testNonWebPagesReturnNull() {
        assertNull(BrowserOpenExternal.openableUrl(null))
        assertNull(BrowserOpenExternal.openableUrl(""))
        assertNull(BrowserOpenExternal.openableUrl("about:blank"))
        assertNull(BrowserOpenExternal.openableUrl("view-source:https://example.com/"))
        assertNull(BrowserOpenExternal.openableUrl("https://"))
        assertNull(BrowserOpenExternal.openableUrl("file:///sdcard/page.html"))
    }

    @Test
    fun testChooserTitleNamesTheSite() {
        assertEquals(
            "Open en.wikipedia.org in",
            BrowserOpenExternal.chooserTitle("https://en.wikipedia.org/wiki/Cat"),
        )
        assertEquals(
            "Open example.com in",
            BrowserOpenExternal.chooserTitle("http://example.com:8080/a?b=1"),
        )
        assertEquals("Open page in", BrowserOpenExternal.chooserTitle("https:///path"))
    }
}
