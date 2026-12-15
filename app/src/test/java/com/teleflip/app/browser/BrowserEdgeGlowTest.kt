package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserEdgeGlowTest {
    @Test
    fun testStoredChoiceAppliesOutsideMiniApps() {
        assertTrue(BrowserEdgeGlow.effective(storedEnabled = true, allowEdgeGlowToggle = true))
        assertFalse(BrowserEdgeGlow.effective(storedEnabled = false, allowEdgeGlowToggle = true))
    }

    @Test
    fun testMiniAppsAlwaysKeepItOn() {
        assertTrue(BrowserEdgeGlow.effective(storedEnabled = true, allowEdgeGlowToggle = false))
        assertTrue(BrowserEdgeGlow.effective(storedEnabled = false, allowEdgeGlowToggle = false))
    }

    @Test
    fun testWordingCarriesTheChoice() {
        assertEquals("🌟 Edge glow: On", BrowserEdgeGlow.menuLabel(true))
        assertEquals("🌟 Edge glow: Off", BrowserEdgeGlow.menuLabel(false))
        assertEquals(
            "Edge glow on — page ends glow when scrolled past",
            BrowserEdgeGlow.announcement(true),
        )
        assertEquals(
            "Edge glow off — page ends stay plain",
            BrowserEdgeGlow.announcement(false),
        )
    }
}
