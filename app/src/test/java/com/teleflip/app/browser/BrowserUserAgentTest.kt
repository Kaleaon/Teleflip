package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserUserAgentTest {
    @Test
    fun testFromIdKnownIds() {
        assertEquals(BrowserUserAgent.DEFAULT, BrowserUserAgent.fromId("default", desktopModeEnabled = false))
        assertEquals(BrowserUserAgent.DESKTOP, BrowserUserAgent.fromId("desktop", desktopModeEnabled = false))
        assertEquals(BrowserUserAgent.IPHONE, BrowserUserAgent.fromId("iphone", desktopModeEnabled = false))
        assertEquals(BrowserUserAgent.TABLET, BrowserUserAgent.fromId("tablet", desktopModeEnabled = false))
    }

    @Test
    fun testFromIdStoredChoiceBeatsDesktopBoolean() {
        assertEquals(BrowserUserAgent.IPHONE, BrowserUserAgent.fromId("iphone", desktopModeEnabled = true))
        assertEquals(BrowserUserAgent.DEFAULT, BrowserUserAgent.fromId("default", desktopModeEnabled = true))
    }

    @Test
    fun testFromIdUnknownAndNullMigrateFromDesktopBoolean() {
        assertEquals(BrowserUserAgent.DESKTOP, BrowserUserAgent.fromId(null, desktopModeEnabled = true))
        assertEquals(BrowserUserAgent.DEFAULT, BrowserUserAgent.fromId(null, desktopModeEnabled = false))
        assertEquals(BrowserUserAgent.DESKTOP, BrowserUserAgent.fromId("bogus", desktopModeEnabled = true))
        assertEquals(BrowserUserAgent.DEFAULT, BrowserUserAgent.fromId("bogus", desktopModeEnabled = false))
    }

    @Test
    fun testDefaultRestoresDefaultAgent() {
        assertEquals("phone-agent", BrowserUserAgent.DEFAULT.userAgentFor("phone-agent"))
        assertFalse(BrowserUserAgent.DEFAULT.wideViewport)
    }

    @Test
    fun testDesktopAgentHasNoMobileOrAndroidTokens() {
        val agent = BrowserUserAgent.DESKTOP.userAgentFor("phone-agent")
        assertEquals(BrowserDesktopMode.DESKTOP_USER_AGENT, agent)
        assertFalse(agent.contains("Mobile"))
        assertFalse(agent.contains("Android"))
        assertTrue(BrowserUserAgent.DESKTOP.wideViewport)
    }

    @Test
    fun testTabletIsWideWithNoMobileToken() {
        val agent = BrowserUserAgent.TABLET.userAgentFor("phone-agent")
        assertTrue(agent.contains("Android"))
        assertFalse(agent.contains("Mobile"))
        assertTrue(BrowserUserAgent.TABLET.wideViewport)
    }

    @Test
    fun testIphoneAgentNamesIphone() {
        val agent = BrowserUserAgent.IPHONE.userAgentFor("phone-agent")
        assertTrue(agent.contains("iPhone"))
        assertFalse(BrowserUserAgent.IPHONE.wideViewport)
    }
}
