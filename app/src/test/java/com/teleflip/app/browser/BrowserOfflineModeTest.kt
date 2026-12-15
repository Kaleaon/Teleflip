package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserOfflineModeTest {
    @Test
    fun testStoredChoiceAppliesOutsideMiniApps() {
        assertTrue(BrowserOfflineMode.effective(storedEnabled = true, allowOfflineToggle = true))
        assertFalse(BrowserOfflineMode.effective(storedEnabled = false, allowOfflineToggle = true))
    }

    @Test
    fun testMiniAppsNeverEnableOfflineMode() {
        assertFalse(BrowserOfflineMode.effective(storedEnabled = true, allowOfflineToggle = false))
        assertFalse(BrowserOfflineMode.effective(storedEnabled = false, allowOfflineToggle = false))
    }

    @Test
    fun testWordingCarriesTheState() {
        assertEquals("📴 Offline mode: on", BrowserOfflineMode.menuLabel(true))
        assertEquals("📴 Offline mode: off", BrowserOfflineMode.menuLabel(false))
        assertEquals(
            "Offline mode on — only pages already saved on the phone will load",
            BrowserOfflineMode.announcement(true),
        )
        assertEquals(
            "Offline mode off — pages load from the network again",
            BrowserOfflineMode.announcement(false),
        )
    }
}
