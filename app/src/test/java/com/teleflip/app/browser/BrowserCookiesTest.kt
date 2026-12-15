package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserCookiesTest {
    @Test
    fun testStoredChoiceAppliesOutsideMiniApps() {
        assertTrue(BrowserCookies.effective(storedEnabled = true, allowCookiesToggle = true))
        assertFalse(BrowserCookies.effective(storedEnabled = false, allowCookiesToggle = true))
    }

    @Test
    fun testMiniAppsAlwaysAcceptCookies() {
        assertTrue(BrowserCookies.effective(storedEnabled = true, allowCookiesToggle = false))
        assertTrue(BrowserCookies.effective(storedEnabled = false, allowCookiesToggle = false))
    }

    @Test
    fun testWordingCarriesTheState() {
        assertEquals("🍪 Cookies: on", BrowserCookies.menuLabel(true))
        assertEquals("🍪 Cookies: off", BrowserCookies.menuLabel(false))
        assertEquals("Cookies on — sites can keep you signed in", BrowserCookies.announcement(true))
        assertEquals("Cookies off — sites may sign you out", BrowserCookies.announcement(false))
    }
}
