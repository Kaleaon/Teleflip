// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserCookieFlushTest {
    @Test
    fun `a plain browsing session flushes its cookies`() {
        assertTrue(BrowserCookieFlush.shouldFlush(privateModeUsed = false, cookiesAccepted = true))
    }

    @Test
    fun `a session that used private mode never flushes`() {
        assertFalse(BrowserCookieFlush.shouldFlush(privateModeUsed = true, cookiesAccepted = true))
    }

    @Test
    fun `cookies turned off means nothing to flush`() {
        assertFalse(BrowserCookieFlush.shouldFlush(privateModeUsed = false, cookiesAccepted = false))
    }

    @Test
    fun `private mode and cookies off together still never flush`() {
        assertFalse(BrowserCookieFlush.shouldFlush(privateModeUsed = true, cookiesAccepted = false))
    }
}
