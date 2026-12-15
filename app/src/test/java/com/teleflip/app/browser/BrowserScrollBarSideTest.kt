package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserScrollBarSideTest {
    @Test
    fun testCycleWrapsThroughBothSides() {
        assertEquals("left", BrowserScrollBarSide.next("right"))
        assertEquals("right", BrowserScrollBarSide.next("left"))
    }

    @Test
    fun testUnknownSanitizesToDefault() {
        assertEquals(BrowserScrollBarSide.DEFAULT_SIDE, BrowserScrollBarSide.sanitize(null))
        assertEquals(BrowserScrollBarSide.DEFAULT_SIDE, BrowserScrollBarSide.sanitize("bogus"))
        assertEquals("left", BrowserScrollBarSide.sanitize(" Left "))
        assertEquals("left", BrowserScrollBarSide.next("bogus"))
    }

    @Test
    fun testMiniAppsAlwaysKeepDefault() {
        assertEquals("left", BrowserScrollBarSide.effective("left", true))
        assertEquals(
            BrowserScrollBarSide.DEFAULT_SIDE,
            BrowserScrollBarSide.effective("left", false),
        )
    }

    @Test
    fun testWordingCarriesTheChoice() {
        assertEquals(
            "📜 Scroll bar side: Right",
            BrowserScrollBarSide.menuLabel("right"),
        )
        assertEquals(
            "📜 Scroll bar side: Left",
            BrowserScrollBarSide.menuLabel("left"),
        )
        assertEquals(
            "Scroll bar side Left",
            BrowserScrollBarSide.announcement("left"),
        )
    }
}
