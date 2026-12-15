package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserContentAccessTest {
    @Test
    fun testStoredChoiceAppliesOutsideMiniApps() {
        assertTrue(BrowserContentAccess.effective(storedEnabled = true, allowContentAccessToggle = true))
        assertFalse(BrowserContentAccess.effective(storedEnabled = false, allowContentAccessToggle = true))
    }

    @Test
    fun testMiniAppsAlwaysKeepContentAccess() {
        assertTrue(BrowserContentAccess.effective(storedEnabled = true, allowContentAccessToggle = false))
        assertTrue(BrowserContentAccess.effective(storedEnabled = false, allowContentAccessToggle = false))
    }

    @Test
    fun testWordingCarriesTheState() {
        assertEquals("📂 Content access: on", BrowserContentAccess.menuLabel(true))
        assertEquals("📂 Content access: off", BrowserContentAccess.menuLabel(false))
        assertEquals(
            "Content access on — pages can load data other apps publish",
            BrowserContentAccess.announcement(true),
        )
        assertEquals(
            "Content access off — pages cannot load data other apps publish",
            BrowserContentAccess.announcement(false),
        )
    }
}
