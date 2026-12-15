package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserSafeBrowsingTest {
    @Test
    fun testStoredChoiceAppliesOutsideMiniApps() {
        assertTrue(BrowserSafeBrowsing.effective(storedEnabled = true, allowSafeBrowsingToggle = true))
        assertFalse(BrowserSafeBrowsing.effective(storedEnabled = false, allowSafeBrowsingToggle = true))
    }

    @Test
    fun testMiniAppsAlwaysKeepSafeBrowsingOn() {
        assertTrue(BrowserSafeBrowsing.effective(storedEnabled = true, allowSafeBrowsingToggle = false))
        assertTrue(BrowserSafeBrowsing.effective(storedEnabled = false, allowSafeBrowsingToggle = false))
    }

    @Test
    fun testWordingCarriesTheState() {
        assertEquals("🛡️ Safe browsing: on", BrowserSafeBrowsing.menuLabel(true))
        assertEquals("🛡️ Safe browsing: off", BrowserSafeBrowsing.menuLabel(false))
        assertEquals(
            "Safe browsing on — known dangerous sites are blocked",
            BrowserSafeBrowsing.announcement(true),
        )
        assertEquals(
            "Safe browsing off — sites are not checked for danger",
            BrowserSafeBrowsing.announcement(false),
        )
    }
}
