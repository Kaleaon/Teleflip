package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserScrollBarFadingTest {
    @Test
    fun testStoredChoiceAppliesOutsideMiniApps() {
        assertTrue(BrowserScrollBarFading.effective(storedEnabled = true, allowFadingToggle = true))
        assertFalse(BrowserScrollBarFading.effective(storedEnabled = false, allowFadingToggle = true))
    }

    @Test
    fun testMiniAppsAlwaysKeepFadingOn() {
        assertTrue(BrowserScrollBarFading.effective(storedEnabled = true, allowFadingToggle = false))
        assertTrue(BrowserScrollBarFading.effective(storedEnabled = false, allowFadingToggle = false))
    }

    @Test
    fun testWordingCarriesTheChoice() {
        assertEquals("📜 Scroll bar fading: On", BrowserScrollBarFading.menuLabel(true))
        assertEquals("📜 Scroll bar fading: Off", BrowserScrollBarFading.menuLabel(false))
        assertEquals(
            "Scroll bar fading on — bars fade when not scrolling",
            BrowserScrollBarFading.announcement(true),
        )
        assertEquals(
            "Scroll bar fading off — bars stay visible",
            BrowserScrollBarFading.announcement(false),
        )
    }
}
