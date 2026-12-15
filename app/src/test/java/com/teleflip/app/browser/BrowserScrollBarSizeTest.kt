package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserScrollBarSizeTest {
    @Test
    fun testCycleWrapsThroughTheLadder() {
        assertEquals(8, BrowserScrollBarSize.next(0))
        assertEquals(12, BrowserScrollBarSize.next(8))
        assertEquals(16, BrowserScrollBarSize.next(12))
        assertEquals(0, BrowserScrollBarSize.next(16))
    }

    @Test
    fun testUnknownValuesSanitizeToDefault() {
        assertEquals(0, BrowserScrollBarSize.sanitize(-1))
        assertEquals(0, BrowserScrollBarSize.sanitize(4))
        assertEquals(0, BrowserScrollBarSize.sanitize(24))
        assertEquals(8, BrowserScrollBarSize.next(24))
    }

    @Test
    fun testMiniAppsAlwaysKeepTheDefault() {
        assertEquals(12, BrowserScrollBarSize.effective(storedDp = 12, allowSizeChoice = true))
        assertEquals(0, BrowserScrollBarSize.effective(storedDp = 12, allowSizeChoice = false))
        assertEquals(0, BrowserScrollBarSize.effective(storedDp = 24, allowSizeChoice = true))
    }

    @Test
    fun testSizePxRestoresCapturedDefaultAndScalesByDensity() {
        assertEquals(7, BrowserScrollBarSize.sizePx(sizeDp = 0, density = 1.5f, defaultPx = 7))
        assertEquals(7, BrowserScrollBarSize.sizePx(sizeDp = 24, density = 1.5f, defaultPx = 7))
        assertEquals(12, BrowserScrollBarSize.sizePx(sizeDp = 8, density = 1.5f, defaultPx = 7))
        assertEquals(16, BrowserScrollBarSize.sizePx(sizeDp = 16, density = 1.0f, defaultPx = 7))
        assertEquals(1, BrowserScrollBarSize.sizePx(sizeDp = 8, density = 0.01f, defaultPx = 7))
    }

    @Test
    fun testWordingCarriesTheChoice() {
        assertEquals("📜 Scroll bar size: Default", BrowserScrollBarSize.menuLabel(0))
        assertEquals("📜 Scroll bar size: Wide", BrowserScrollBarSize.menuLabel(8))
        assertEquals("Scroll bar size Widest", BrowserScrollBarSize.announcement(16))
        assertEquals("Scroll bar size Default", BrowserScrollBarSize.announcement(24))
    }
}
