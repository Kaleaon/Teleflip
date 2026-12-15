package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserDomStorageTest {
    @Test
    fun testStoredChoiceAppliesOutsideMiniApps() {
        assertTrue(BrowserDomStorage.effective(storedEnabled = true, allowDomStorageToggle = true))
        assertFalse(BrowserDomStorage.effective(storedEnabled = false, allowDomStorageToggle = true))
    }

    @Test
    fun testMiniAppsAlwaysEnableDomStorage() {
        assertTrue(BrowserDomStorage.effective(storedEnabled = true, allowDomStorageToggle = false))
        assertTrue(BrowserDomStorage.effective(storedEnabled = false, allowDomStorageToggle = false))
    }

    @Test
    fun testWordingCarriesTheState() {
        assertEquals("💾 DOM storage: on", BrowserDomStorage.menuLabel(true))
        assertEquals("💾 DOM storage: off", BrowserDomStorage.menuLabel(false))
        assertEquals(
            "DOM storage on — sites can store data on the phone",
            BrowserDomStorage.announcement(true),
        )
        assertEquals(
            "DOM storage off — sites cannot store data; some may break",
            BrowserDomStorage.announcement(false),
        )
    }
}
