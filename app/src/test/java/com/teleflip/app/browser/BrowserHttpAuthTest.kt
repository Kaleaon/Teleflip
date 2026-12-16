// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserHttpAuthTest {
    @Test
    fun `host is trimmed for the title`() {
        assertEquals("router.local", BrowserHttpAuth.hostLabel("  router.local "))
        assertEquals("192.168.1.1", BrowserHttpAuth.hostLabel("192.168.1.1"))
    }

    @Test
    fun `missing host reads as empty`() {
        assertEquals("", BrowserHttpAuth.hostLabel(null))
        assertEquals("", BrowserHttpAuth.hostLabel(""))
        assertEquals("", BrowserHttpAuth.hostLabel("   "))
    }

    @Test
    fun `realm is trimmed and kept whole when short`() {
        assertEquals("Members only", BrowserHttpAuth.realmText("  Members only "))
    }

    @Test
    fun `missing realm reads as empty`() {
        assertEquals("", BrowserHttpAuth.realmText(null))
        assertEquals("", BrowserHttpAuth.realmText(""))
        assertEquals("", BrowserHttpAuth.realmText("  \n\t "))
    }

    @Test
    fun `realm control characters are stripped`() {
        assertEquals("SafeArea", BrowserHttpAuth.realmText("Safe\u0007Area"))
        assertEquals("ab", BrowserHttpAuth.realmText("a\u001Bb"))
    }

    @Test
    fun `long realm is capped with an ellipsis`() {
        val realm = "x".repeat(BrowserHttpAuth.MAX_REALM_LENGTH + 40)
        val shown = BrowserHttpAuth.realmText(realm)
        assertEquals(BrowserHttpAuth.MAX_REALM_LENGTH + 1, shown.length)
        assertEquals("…", shown.takeLast(1))
    }
}
