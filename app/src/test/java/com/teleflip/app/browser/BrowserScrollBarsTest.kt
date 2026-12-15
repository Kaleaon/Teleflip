package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserScrollBarsTest {
    @Test
    fun testStoredChoiceAppliesOutsideMiniApps() {
        assertTrue(BrowserScrollBars.effective(storedEnabled = true, allowScrollBarsToggle = true))
        assertFalse(BrowserScrollBars.effective(storedEnabled = false, allowScrollBarsToggle = true))
    }

    @Test
    fun testMiniAppsAlwaysKeepThemOn() {
        assertTrue(BrowserScrollBars.effective(storedEnabled = true, allowScrollBarsToggle = false))
        assertTrue(BrowserScrollBars.effective(storedEnabled = false, allowScrollBarsToggle = false))
    }

    @Test
    fun testWordingCarriesTheChoice() {
        assertEquals("↕️ Scroll bars: On", BrowserScrollBars.menuLabel(true))
        assertEquals("↕️ Scroll bars: Off", BrowserScrollBars.menuLabel(false))
        assertEquals(
            "Scroll bars on — page position shows while scrolling",
            BrowserScrollBars.announcement(true),
        )
        assertEquals(
            "Scroll bars off — pages use the full screen width",
            BrowserScrollBars.announcement(false),
        )
    }
}
