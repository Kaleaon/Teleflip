package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserDesktopModeTest {
    @Test
    fun testDesktopAgentHasNoMobileTokens() {
        val agent = BrowserDesktopMode.DESKTOP_USER_AGENT
        assertTrue(agent.contains("X11; Linux x86_64"))
        assertFalse(agent.contains("Android"))
        assertFalse(agent.contains("Mobile"))
    }

    @Test
    fun testUserAgentForEnabledIsDesktop() {
        assertEquals(
            BrowserDesktopMode.DESKTOP_USER_AGENT,
            BrowserDesktopMode.userAgentFor(enabled = true, defaultUserAgent = "phone-agent"),
        )
    }

    @Test
    fun testUserAgentForDisabledRestoresDefault() {
        assertEquals(
            "phone-agent",
            BrowserDesktopMode.userAgentFor(enabled = false, defaultUserAgent = "phone-agent"),
        )
    }
}
