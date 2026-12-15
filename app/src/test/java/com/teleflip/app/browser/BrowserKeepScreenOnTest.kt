package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserKeepScreenOnTest {
    @Test
    fun testStoredChoiceAppliesOutsideMiniApps() {
        assertTrue(BrowserKeepScreenOn.effective(storedEnabled = true, allowKeepScreenOn = true))
        assertFalse(BrowserKeepScreenOn.effective(storedEnabled = false, allowKeepScreenOn = true))
    }

    @Test
    fun testMiniAppsNeverHoldTheScreen() {
        assertFalse(BrowserKeepScreenOn.effective(storedEnabled = true, allowKeepScreenOn = false))
        assertFalse(BrowserKeepScreenOn.effective(storedEnabled = false, allowKeepScreenOn = false))
    }

    @Test
    fun testWordingCarriesTheState() {
        assertEquals("💡 Keep screen on: on", BrowserKeepScreenOn.menuLabel(true))
        assertEquals("💡 Keep screen on: off", BrowserKeepScreenOn.menuLabel(false))
        assertEquals("Screen will stay on in the browser", BrowserKeepScreenOn.announcement(true))
        assertEquals("Screen timeout back to normal", BrowserKeepScreenOn.announcement(false))
    }
}
