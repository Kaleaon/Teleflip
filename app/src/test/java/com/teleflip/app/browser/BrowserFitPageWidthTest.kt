package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserFitPageWidthTest {
    @Test
    fun testStoredChoiceAppliesOutsideMiniApps() {
        assertTrue(BrowserFitPageWidth.effective(storedEnabled = true, allowFitPageWidthToggle = true))
        assertFalse(BrowserFitPageWidth.effective(storedEnabled = false, allowFitPageWidthToggle = true))
    }

    @Test
    fun testMiniAppsAlwaysKeepItOff() {
        assertFalse(BrowserFitPageWidth.effective(storedEnabled = true, allowFitPageWidthToggle = false))
        assertFalse(BrowserFitPageWidth.effective(storedEnabled = false, allowFitPageWidthToggle = false))
    }

    @Test
    fun testWordingCarriesTheChoice() {
        assertEquals("↔️ Fit page width: On", BrowserFitPageWidth.menuLabel(true))
        assertEquals("↔️ Fit page width: Off", BrowserFitPageWidth.menuLabel(false))
        assertEquals(
            "Fit page width on — wide pages zoom out to fit the screen",
            BrowserFitPageWidth.announcement(true),
        )
        assertEquals(
            "Fit page width off — pages render at phone width",
            BrowserFitPageWidth.announcement(false),
        )
    }
}
