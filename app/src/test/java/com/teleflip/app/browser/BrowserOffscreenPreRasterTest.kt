package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserOffscreenPreRasterTest {
    @Test
    fun testStoredChoiceAppliesOutsideMiniApps() {
        assertTrue(BrowserOffscreenPreRaster.effective(storedEnabled = true, allowPreRasterToggle = true))
        assertFalse(BrowserOffscreenPreRaster.effective(storedEnabled = false, allowPreRasterToggle = true))
    }

    @Test
    fun testMiniAppsAlwaysKeepItOff() {
        assertFalse(BrowserOffscreenPreRaster.effective(storedEnabled = true, allowPreRasterToggle = false))
        assertFalse(BrowserOffscreenPreRaster.effective(storedEnabled = false, allowPreRasterToggle = false))
    }

    @Test
    fun testWordingCarriesTheChoice() {
        assertEquals("🖼️ Pre-render off-screen: On", BrowserOffscreenPreRaster.menuLabel(true))
        assertEquals("🖼️ Pre-render off-screen: Off", BrowserOffscreenPreRaster.menuLabel(false))
        assertEquals(
            "Pre-render off-screen on — smoother scrolling, uses more memory",
            BrowserOffscreenPreRaster.announcement(true),
        )
        assertEquals(
            "Pre-render off-screen off — pages draw as you scroll",
            BrowserOffscreenPreRaster.announcement(false),
        )
    }
}
