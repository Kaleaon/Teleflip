package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserPopupsTest {
    @Test
    fun testStoredChoiceAppliesOutsideMiniApps() {
        assertTrue(BrowserPopups.effective(storedEnabled = true, allowPopupsToggle = true))
        assertFalse(BrowserPopups.effective(storedEnabled = false, allowPopupsToggle = true))
    }

    @Test
    fun testMiniAppsNeverEnablePopups() {
        assertFalse(BrowserPopups.effective(storedEnabled = true, allowPopupsToggle = false))
        assertFalse(BrowserPopups.effective(storedEnabled = false, allowPopupsToggle = false))
    }

    @Test
    fun testWordingCarriesTheState() {
        assertEquals("🪟 Pop-up windows: on", BrowserPopups.menuLabel(true))
        assertEquals("🪟 Pop-up windows: off", BrowserPopups.menuLabel(false))
        assertEquals(
            "Pop-up windows on — pages can open extra windows by themselves",
            BrowserPopups.announcement(true),
        )
        assertEquals(
            "Pop-up windows off — pages cannot open extra windows by themselves",
            BrowserPopups.announcement(false),
        )
    }
}
