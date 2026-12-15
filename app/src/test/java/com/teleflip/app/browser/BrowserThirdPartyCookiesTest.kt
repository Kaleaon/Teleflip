package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserThirdPartyCookiesTest {
    @Test
    fun testStoredChoiceAppliesOutsideMiniApps() {
        assertTrue(BrowserThirdPartyCookies.effective(storedEnabled = true, allowThirdPartyCookiesToggle = true))
        assertFalse(BrowserThirdPartyCookies.effective(storedEnabled = false, allowThirdPartyCookiesToggle = true))
    }

    @Test
    fun testMiniAppsNeverAcceptThirdPartyCookies() {
        assertFalse(BrowserThirdPartyCookies.effective(storedEnabled = true, allowThirdPartyCookiesToggle = false))
        assertFalse(BrowserThirdPartyCookies.effective(storedEnabled = false, allowThirdPartyCookiesToggle = false))
    }

    @Test
    fun testWordingCarriesTheState() {
        assertEquals("🍪 Third-party cookies: on", BrowserThirdPartyCookies.menuLabel(true))
        assertEquals("🍪 Third-party cookies: off", BrowserThirdPartyCookies.menuLabel(false))
        assertEquals(
            "Third-party cookies on — embedded content can remember you",
            BrowserThirdPartyCookies.announcement(true),
        )
        assertEquals(
            "Third-party cookies off — embedded content cannot track you",
            BrowserThirdPartyCookies.announcement(false),
        )
    }
}
