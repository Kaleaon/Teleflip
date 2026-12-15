package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserPageBackgroundTest {
    @Test
    fun testCycleWrapsThroughTheColours() {
        assertEquals(-16777216, BrowserPageBackground.next(-1))
        assertEquals(-14606047, BrowserPageBackground.next(-16777216))
        assertEquals(-1, BrowserPageBackground.next(-14606047))
    }

    @Test
    fun testColoursAreTheOpaqueArgbValues() {
        // 0xFFFFFFFF / 0xFF000000 / 0xFF212121 as
        // signed ints: white must stay the shipped
        // platform background exactly.
        assertEquals(-1, BrowserPageBackground.WHITE)
        assertEquals(-16777216, BrowserPageBackground.BLACK)
        assertEquals(-14606047, BrowserPageBackground.DARK_GREY)
    }

    @Test
    fun testUnknownValuesSanitizeToWhite() {
        assertEquals(-1, BrowserPageBackground.sanitize(0))
        assertEquals(-1, BrowserPageBackground.sanitize(0xFF0000))
        assertEquals(-1, BrowserPageBackground.sanitize(99))
        assertEquals(-16777216, BrowserPageBackground.next(99))
    }

    @Test
    fun testMiniAppsAlwaysKeepWhite() {
        assertEquals(
            -16777216,
            BrowserPageBackground.effective(storedColour = -16777216, allowBackgroundChoice = true),
        )
        assertEquals(
            -1,
            BrowserPageBackground.effective(storedColour = -16777216, allowBackgroundChoice = false),
        )
        assertEquals(
            -1,
            BrowserPageBackground.effective(storedColour = 99, allowBackgroundChoice = true),
        )
    }

    @Test
    fun testWordingCarriesTheChoice() {
        assertEquals("🎨 Page background: White", BrowserPageBackground.menuLabel(-1))
        assertEquals("🎨 Page background: Black", BrowserPageBackground.menuLabel(-16777216))
        assertEquals("🎨 Page background: Dark grey", BrowserPageBackground.menuLabel(-14606047))
        assertEquals("Page background Black", BrowserPageBackground.announcement(-16777216))
        assertEquals("Page background White", BrowserPageBackground.announcement(99))
    }
}
