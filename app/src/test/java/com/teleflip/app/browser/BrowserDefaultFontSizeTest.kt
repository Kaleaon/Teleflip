package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserDefaultFontSizeTest {
    @Test
    fun testStoredChoiceAppliesOutsideMiniApps() {
        assertEquals(20, BrowserDefaultFontSize.effective(20, allowFontSizeChoice = true))
        assertEquals(16, BrowserDefaultFontSize.effective(16, allowFontSizeChoice = true))
    }

    @Test
    fun testMiniAppsAlwaysKeepTheDefault() {
        assertEquals(16, BrowserDefaultFontSize.effective(24, allowFontSizeChoice = false))
        assertEquals(16, BrowserDefaultFontSize.effective(12, allowFontSizeChoice = false))
    }

    @Test
    fun testCycleWrapsAndStaleValuesSanitize() {
        assertEquals(18, BrowserDefaultFontSize.next(16))
        assertEquals(12, BrowserDefaultFontSize.next(24))
        assertEquals(18, BrowserDefaultFontSize.sanitize(19))
        assertEquals(24, BrowserDefaultFontSize.sanitize(72))
        assertEquals(12, BrowserDefaultFontSize.sanitize(0))
        assertEquals(12, BrowserDefaultFontSize.sanitize(-4))
    }

    @Test
    fun testWordingCarriesTheChoice() {
        assertEquals("🔡 Default font size: 16", BrowserDefaultFontSize.menuLabel(16))
        assertEquals(
            "Default font size 20 — page text with no size of its own renders this big",
            BrowserDefaultFontSize.announcement(20),
        )
    }
}
