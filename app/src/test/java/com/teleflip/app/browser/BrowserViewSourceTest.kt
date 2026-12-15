package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserViewSourceTest {
    @Test
    fun testHttpsPageKeepsPathQueryAndFragment() {
        assertEquals(
            "view-source:https://example.com/a/b?x=1#top",
            BrowserViewSource.viewSourceUrlFor("https://example.com/a/b?x=1#top"),
        )
    }

    @Test
    fun testHttpPageQualifies() {
        assertEquals(
            "view-source:http://example.com/",
            BrowserViewSource.viewSourceUrlFor("http://example.com/"),
        )
    }

    @Test
    fun testAlreadyViewingSourceIsRefused() {
        assertNull(BrowserViewSource.viewSourceUrlFor("view-source:https://example.com/"))
        assertNull(BrowserViewSource.viewSourceUrlFor("VIEW-SOURCE:https://example.com/"))
    }

    @Test
    fun testNonWebAndHostlessPagesAreRefused() {
        assertNull(BrowserViewSource.viewSourceUrlFor("about:blank"))
        assertNull(BrowserViewSource.viewSourceUrlFor("data:text/html,hi"))
        assertNull(BrowserViewSource.viewSourceUrlFor("file:///sdcard/x.html"))
        assertNull(BrowserViewSource.viewSourceUrlFor("https:///no-host"))
        assertNull(BrowserViewSource.viewSourceUrlFor(""))
        assertNull(BrowserViewSource.viewSourceUrlFor(null))
    }

    @Test
    fun testIsViewSource() {
        assertTrue(BrowserViewSource.isViewSource("view-source:https://example.com/"))
        assertTrue(BrowserViewSource.isViewSource(" VIEW-SOURCE:https://example.com/"))
        assertFalse(BrowserViewSource.isViewSource("https://example.com/"))
        assertFalse(BrowserViewSource.isViewSource(null))
    }
}
