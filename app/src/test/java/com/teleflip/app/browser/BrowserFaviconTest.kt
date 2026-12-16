// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserFaviconTest {
    @Test
    fun `host is normalised for comparison`() {
        assertEquals("example.com", BrowserFavicon.hostOf("https://www.Example.com:8443/page?x=1"))
        assertEquals("example.com", BrowserFavicon.hostOf("https://user@example.com/"))
        assertEquals("sub.example.co.uk", BrowserFavicon.hostOf("http://sub.example.co.uk"))
    }

    @Test
    fun `hostless urls have no host`() {
        assertNull(BrowserFavicon.hostOf(null))
        assertNull(BrowserFavicon.hostOf(""))
        assertNull(BrowserFavicon.hostOf("about:blank"))
        assertNull(BrowserFavicon.hostOf("data:text/html,hi"))
    }

    @Test
    fun `only sane icon sizes show`() {
        assertTrue(BrowserFavicon.shouldShow(16, 16))
        assertTrue(BrowserFavicon.shouldShow(BrowserFavicon.MAX_ICON_PX, 1))
        assertFalse(BrowserFavicon.shouldShow(0, 16))
        assertFalse(BrowserFavicon.shouldShow(16, -1))
        assertFalse(BrowserFavicon.shouldShow(BrowserFavicon.MAX_ICON_PX + 1, 16))
    }

    @Test
    fun `icon fits the title box keeping aspect`() {
        assertEquals(BrowserFavicon.Size(24, 24), BrowserFavicon.displaySize(16, 16, 24))
        assertEquals(BrowserFavicon.Size(24, 12), BrowserFavicon.displaySize(64, 32, 24))
        assertEquals(BrowserFavicon.Size(12, 24), BrowserFavicon.displaySize(32, 64, 24))
        assertNull(BrowserFavicon.displaySize(0, 16, 24))
        assertNull(BrowserFavicon.displaySize(16, 16, 0))
    }

    @Test
    fun `gap scales with the box and stays bounded`() {
        assertEquals(6, BrowserFavicon.gapPx(24))
        assertEquals(2, BrowserFavicon.gapPx(4))
        assertEquals(16, BrowserFavicon.gapPx(200))
    }

    @Test
    fun `same host keeps the icon, a new host clears it`() {
        assertFalse(BrowserFavicon.shouldClear(true, "example.com", "https://www.example.com/other"))
        assertTrue(BrowserFavicon.shouldClear(true, "example.com", "https://other.example/"))
        assertTrue(BrowserFavicon.shouldClear(true, "example.com", "about:blank"))
        assertFalse(BrowserFavicon.shouldClear(false, null, "https://other.example/"))
    }
}
