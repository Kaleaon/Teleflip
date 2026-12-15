package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserScrollBarFadeDelayTest {
    @Test
    fun testCycleWrapsThroughTheLadder() {
        assertEquals(1000, BrowserScrollBarFadeDelay.next(300))
        assertEquals(2500, BrowserScrollBarFadeDelay.next(1000))
        assertEquals(5000, BrowserScrollBarFadeDelay.next(2500))
        assertEquals(300, BrowserScrollBarFadeDelay.next(5000))
    }

    @Test
    fun testUnknownValuesSanitizeToDefault() {
        assertEquals(300, BrowserScrollBarFadeDelay.sanitize(0))
        assertEquals(300, BrowserScrollBarFadeDelay.sanitize(-1))
        assertEquals(300, BrowserScrollBarFadeDelay.sanitize(1234))
        assertEquals(1000, BrowserScrollBarFadeDelay.next(1234))
    }

    @Test
    fun testMiniAppsAlwaysKeepTheDefault() {
        assertEquals(2500, BrowserScrollBarFadeDelay.effective(storedMs = 2500, allowDelayChoice = true))
        assertEquals(300, BrowserScrollBarFadeDelay.effective(storedMs = 2500, allowDelayChoice = false))
        assertEquals(300, BrowserScrollBarFadeDelay.effective(storedMs = 1234, allowDelayChoice = true))
    }

    @Test
    fun testWordingCarriesTheChoice() {
        assertEquals("📜 Scroll bar fade delay: Default", BrowserScrollBarFadeDelay.menuLabel(300))
        assertEquals("📜 Scroll bar fade delay: 2.5 seconds", BrowserScrollBarFadeDelay.menuLabel(2500))
        assertEquals("Scroll bar fade delay 5 seconds", BrowserScrollBarFadeDelay.announcement(5000))
        assertEquals("Scroll bar fade delay Default", BrowserScrollBarFadeDelay.announcement(1234))
    }
}
