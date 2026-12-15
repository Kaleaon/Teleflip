package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserScrollBarFadeDurationTest {
    @Test
    fun testCycleWrapsThroughTheLadder() {
        assertEquals(500, BrowserScrollBarFadeDuration.next(250))
        assertEquals(1000, BrowserScrollBarFadeDuration.next(500))
        assertEquals(2000, BrowserScrollBarFadeDuration.next(1000))
        assertEquals(250, BrowserScrollBarFadeDuration.next(2000))
    }

    @Test
    fun testUnknownValuesSanitizeToDefault() {
        assertEquals(250, BrowserScrollBarFadeDuration.sanitize(0))
        assertEquals(250, BrowserScrollBarFadeDuration.sanitize(-1))
        assertEquals(250, BrowserScrollBarFadeDuration.sanitize(750))
        assertEquals(500, BrowserScrollBarFadeDuration.next(750))
    }

    @Test
    fun testMiniAppsAlwaysKeepTheDefault() {
        assertEquals(1000, BrowserScrollBarFadeDuration.effective(storedMs = 1000, allowDurationChoice = true))
        assertEquals(250, BrowserScrollBarFadeDuration.effective(storedMs = 1000, allowDurationChoice = false))
        assertEquals(250, BrowserScrollBarFadeDuration.effective(storedMs = 750, allowDurationChoice = true))
    }

    @Test
    fun testWordingCarriesTheChoice() {
        assertEquals("📜 Scroll bar fade duration: Default", BrowserScrollBarFadeDuration.menuLabel(250))
        assertEquals("📜 Scroll bar fade duration: 0.5 seconds", BrowserScrollBarFadeDuration.menuLabel(500))
        assertEquals("Scroll bar fade duration 2 seconds", BrowserScrollBarFadeDuration.announcement(2000))
        assertEquals("Scroll bar fade duration Default", BrowserScrollBarFadeDuration.announcement(750))
    }
}
