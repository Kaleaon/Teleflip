// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserRedirectLoopTest {
    @Test
    fun `host is named for the error page`() {
        assertEquals("example.com", BrowserRedirectLoop.hostLabel("https://example.com/login"))
        assertEquals("example.com", BrowserRedirectLoop.hostLabel("http://user@example.com:8080/a"))
        assertEquals("sub.example.co.uk", BrowserRedirectLoop.hostLabel("https://SUB.Example.CO.UK/a?b#c"))
    }

    @Test
    fun `unusable addresses name no host`() {
        assertNull(BrowserRedirectLoop.hostLabel(null))
        assertNull(BrowserRedirectLoop.hostLabel(""))
        assertNull(BrowserRedirectLoop.hostLabel("about:blank"))
        assertNull(BrowserRedirectLoop.hostLabel("file:///sdcard/a.html"))
        assertNull(BrowserRedirectLoop.hostLabel("https://localhost/a"))
        assertNull(BrowserRedirectLoop.hostLabel("https://exa mple.com/a"))
        assertNull(BrowserRedirectLoop.hostLabel("https://.example.com/a"))
    }

    @Test
    fun `host label is capped`() {
        val label = BrowserRedirectLoop.hostLabel("https://${"a".repeat(100)}.example.com/")
        assertTrue(label!!.length <= 80)
    }

    @Test
    fun `retry only reloads a clean web address`() {
        assertEquals(
            "https://example.com/login",
            BrowserRedirectLoop.retryUrl(" https://example.com/login "),
        )
        assertNull(BrowserRedirectLoop.retryUrl(null))
        assertNull(BrowserRedirectLoop.retryUrl("about:blank"))
        assertNull(BrowserRedirectLoop.retryUrl("javascript:alert(1)"))
        assertNull(BrowserRedirectLoop.retryUrl("https://localhost/admin"))
    }
}
