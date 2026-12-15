package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserSoftwareRenderingTest {
    @Test
    fun testStoredChoiceAppliesOutsideMiniApps() {
        assertTrue(
            BrowserSoftwareRendering.effective(
                storedEnabled = true,
                allowSoftwareRenderingToggle = true,
            ),
        )
        assertFalse(
            BrowserSoftwareRendering.effective(
                storedEnabled = false,
                allowSoftwareRenderingToggle = true,
            ),
        )
    }

    @Test
    fun testMiniAppsAlwaysKeepItOff() {
        assertFalse(
            BrowserSoftwareRendering.effective(
                storedEnabled = true,
                allowSoftwareRenderingToggle = false,
            ),
        )
        assertFalse(
            BrowserSoftwareRendering.effective(
                storedEnabled = false,
                allowSoftwareRenderingToggle = false,
            ),
        )
    }

    @Test
    fun testLayerTypesMatchThePlatformConstants() {
        // View.LAYER_TYPE_NONE / LAYER_TYPE_SOFTWARE:
        // off must restore the shipped default exactly,
        // not force a hardware layer.
        assertEquals(0, BrowserSoftwareRendering.layerType(enabled = false))
        assertEquals(1, BrowserSoftwareRendering.layerType(enabled = true))
    }

    @Test
    fun testWordingCarriesTheChoice() {
        assertEquals("🖥 Software rendering: On", BrowserSoftwareRendering.menuLabel(true))
        assertEquals("🖥 Software rendering: Off", BrowserSoftwareRendering.menuLabel(false))
        assertEquals(
            "Software rendering on — pages draw without the graphics chip, may scroll slower",
            BrowserSoftwareRendering.announcement(true),
        )
        assertEquals(
            "Software rendering off — pages draw the normal fast way",
            BrowserSoftwareRendering.announcement(false),
        )
    }
}
