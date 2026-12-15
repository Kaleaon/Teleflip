package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserFixedFontSizeTest {
    @Test
    fun testStoredChoiceAppliesOutsideMiniApps() {
        assertEquals(17, BrowserFixedFontSize.effective(17, allowFixedSizeChoice = true))
        assertEquals(13, BrowserFixedFontSize.effective(13, allowFixedSizeChoice = true))
    }

    @Test
    fun testMiniAppsAlwaysKeepTheDefault() {
        assertEquals(13, BrowserFixedFontSize.effective(20, allowFixedSizeChoice = false))
        assertEquals(13, BrowserFixedFontSize.effective(10, allowFixedSizeChoice = false))
    }

    @Test
    fun testCycleWrapsAndStaleValuesSanitize() {
        assertEquals(15, BrowserFixedFontSize.next(13))
        assertEquals(10, BrowserFixedFontSize.next(20))
        assertEquals(15, BrowserFixedFontSize.sanitize(16))
        assertEquals(20, BrowserFixedFontSize.sanitize(72))
        assertEquals(10, BrowserFixedFontSize.sanitize(0))
        assertEquals(10, BrowserFixedFontSize.sanitize(-4))
    }

    @Test
    fun testWordingCarriesTheChoice() {
        assertEquals("🔡 Fixed font size: 13", BrowserFixedFontSize.menuLabel(13))
        assertEquals(
            "Fixed font size 17 — code and monospace text with no size of its own renders this big",
            BrowserFixedFontSize.announcement(17),
        )
    }
}
