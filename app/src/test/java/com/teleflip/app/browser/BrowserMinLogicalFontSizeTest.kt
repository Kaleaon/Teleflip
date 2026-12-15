package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserMinLogicalFontSizeTest {
    @Test
    fun testStoredChoiceAppliesOutsideMiniApps() {
        assertEquals(16, BrowserMinLogicalFontSize.effective(16, allowMinLogicalChoice = true))
        assertEquals(8, BrowserMinLogicalFontSize.effective(8, allowMinLogicalChoice = true))
    }

    @Test
    fun testMiniAppsAlwaysKeepTheDefault() {
        assertEquals(8, BrowserMinLogicalFontSize.effective(24, allowMinLogicalChoice = false))
        assertEquals(8, BrowserMinLogicalFontSize.effective(12, allowMinLogicalChoice = false))
    }

    @Test
    fun testCycleWrapsAndStaleValuesSanitize() {
        assertEquals(12, BrowserMinLogicalFontSize.next(8))
        assertEquals(8, BrowserMinLogicalFontSize.next(24))
        assertEquals(16, BrowserMinLogicalFontSize.sanitize(18))
        assertEquals(24, BrowserMinLogicalFontSize.sanitize(72))
        assertEquals(8, BrowserMinLogicalFontSize.sanitize(0))
        assertEquals(8, BrowserMinLogicalFontSize.sanitize(-4))
    }

    @Test
    fun testWordingCarriesTheChoice() {
        assertEquals("🔠 Minimum relative font size: 8", BrowserMinLogicalFontSize.menuLabel(8))
        assertEquals(
            "Minimum relative font size 16 — text sized relative to the page is shown at least this big",
            BrowserMinLogicalFontSize.announcement(16),
        )
    }
}
