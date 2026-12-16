// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BrowserFocusRequestTest {
    @Test
    fun `a page asking while nothing guards it gets focus`() {
        assertEquals(
            BrowserFocusRequest.Decision.FOCUS_PAGE,
            BrowserFocusRequest.decision(addressBarFocused = false, fullscreen = false, pageFocused = false),
        )
    }

    @Test
    fun `a page never steals the keys from address typing`() {
        assertEquals(
            BrowserFocusRequest.Decision.KEEP_ADDRESS_BAR,
            BrowserFocusRequest.decision(addressBarFocused = true, fullscreen = false, pageFocused = false),
        )
    }

    @Test
    fun `a page never takes focus out of fullscreen video`() {
        assertEquals(
            BrowserFocusRequest.Decision.KEEP_FULLSCREEN,
            BrowserFocusRequest.decision(addressBarFocused = false, fullscreen = true, pageFocused = false),
        )
    }

    @Test
    fun `fullscreen wins over typing and typing wins over already focused`() {
        assertEquals(
            BrowserFocusRequest.Decision.KEEP_FULLSCREEN,
            BrowserFocusRequest.decision(addressBarFocused = true, fullscreen = true, pageFocused = true),
        )
        assertEquals(
            BrowserFocusRequest.Decision.KEEP_ADDRESS_BAR,
            BrowserFocusRequest.decision(addressBarFocused = true, fullscreen = false, pageFocused = true),
        )
    }

    @Test
    fun `a page that already has focus needs no move`() {
        assertEquals(
            BrowserFocusRequest.Decision.ALREADY_FOCUSED,
            BrowserFocusRequest.decision(addressBarFocused = false, fullscreen = false, pageFocused = true),
        )
    }

    @Test
    fun `only a focus move is announced`() {
        assertEquals("Page focused", BrowserFocusRequest.announcement(BrowserFocusRequest.Decision.FOCUS_PAGE))
        assertNull(BrowserFocusRequest.announcement(BrowserFocusRequest.Decision.KEEP_ADDRESS_BAR))
        assertNull(BrowserFocusRequest.announcement(BrowserFocusRequest.Decision.KEEP_FULLSCREEN))
        assertNull(BrowserFocusRequest.announcement(BrowserFocusRequest.Decision.ALREADY_FOCUSED))
    }
}
