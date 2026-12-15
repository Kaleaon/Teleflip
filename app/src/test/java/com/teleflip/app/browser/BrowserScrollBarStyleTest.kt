package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserScrollBarStyleTest {
    @Test
    fun testCycleWrapsThroughAllStyles() {
        assertEquals("inside-inset", BrowserScrollBarStyle.next("inside-overlay"))
        assertEquals("outside-overlay", BrowserScrollBarStyle.next("inside-inset"))
        assertEquals("outside-inset", BrowserScrollBarStyle.next("outside-overlay"))
        assertEquals("inside-overlay", BrowserScrollBarStyle.next("outside-inset"))
    }

    @Test
    fun testUnknownSanitizesToDefault() {
        assertEquals(BrowserScrollBarStyle.DEFAULT_STYLE, BrowserScrollBarStyle.sanitize(null))
        assertEquals(BrowserScrollBarStyle.DEFAULT_STYLE, BrowserScrollBarStyle.sanitize("bogus"))
        assertEquals("inside-inset", BrowserScrollBarStyle.sanitize(" Inside-Inset "))
        assertEquals("inside-inset", BrowserScrollBarStyle.next("bogus"))
    }

    @Test
    fun testMiniAppsAlwaysKeepDefault() {
        assertEquals("outside-inset", BrowserScrollBarStyle.effective("outside-inset", true))
        assertEquals(
            BrowserScrollBarStyle.DEFAULT_STYLE,
            BrowserScrollBarStyle.effective("outside-inset", false),
        )
    }

    @Test
    fun testWordingCarriesTheChoice() {
        assertEquals(
            "📜 Scroll bar style: Inside, over page",
            BrowserScrollBarStyle.menuLabel("inside-overlay"),
        )
        assertEquals(
            "📜 Scroll bar style: Outside, beside text",
            BrowserScrollBarStyle.menuLabel("outside-inset"),
        )
        assertEquals(
            "Scroll bar style Inside, beside text",
            BrowserScrollBarStyle.announcement("inside-inset"),
        )
    }
}
