package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserMinFontSizeTest {
    @Test
    fun testStoredChoiceAppliesOutsideMiniApps() {
        assertEquals(16, BrowserMinFontSize.effective(16, allowMinFontChoice = true))
        assertEquals(8, BrowserMinFontSize.effective(8, allowMinFontChoice = true))
    }

    @Test
    fun testMiniAppsAlwaysKeepTheDefault() {
        assertEquals(8, BrowserMinFontSize.effective(24, allowMinFontChoice = false))
        assertEquals(8, BrowserMinFontSize.effective(12, allowMinFontChoice = false))
    }

    @Test
    fun testCycleWrapsAndStaleValuesSanitize() {
        assertEquals(12, BrowserMinFontSize.next(8))
        assertEquals(8, BrowserMinFontSize.next(24))
        assertEquals(16, BrowserMinFontSize.sanitize(18))
        assertEquals(24, BrowserMinFontSize.sanitize(72))
        assertEquals(8, BrowserMinFontSize.sanitize(0))
        assertEquals(8, BrowserMinFontSize.sanitize(-4))
    }

    @Test
    fun testWordingCarriesTheChoice() {
        assertEquals("🔠 Minimum font size: 8", BrowserMinFontSize.menuLabel(8))
        assertEquals(
            "Minimum font size 20 — smaller page text is shown at least this big",
            BrowserMinFontSize.announcement(20),
        )
    }
}
