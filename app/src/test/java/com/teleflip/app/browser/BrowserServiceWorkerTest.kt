// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserServiceWorkerTest {
    @Test
    fun `an https worker request goes through the ad-block`() {
        assertTrue(BrowserServiceWorker.shouldIntercept("https://tracker.example/pixel.gif"))
    }

    @Test
    fun `an http worker request goes through the ad-block`() {
        assertTrue(BrowserServiceWorker.shouldIntercept("http://ads.example/banner.js"))
    }

    @Test
    fun `scheme case and stray spaces do not dodge the intercept`() {
        assertTrue(BrowserServiceWorker.shouldIntercept("  HTTPS://tracker.example/pixel.gif  "))
    }

    @Test
    fun `non-web schemes are left to the platform`() {
        assertFalse(BrowserServiceWorker.shouldIntercept("data:text/plain;base64,aGk="))
        assertFalse(BrowserServiceWorker.shouldIntercept("blob:https://example.com/1234"))
        assertFalse(BrowserServiceWorker.shouldIntercept("file:///sdcard/page.html"))
        assertFalse(BrowserServiceWorker.shouldIntercept("javascript:void(0)"))
    }

    @Test
    fun `a lookalike scheme is not a web scheme`() {
        assertFalse(BrowserServiceWorker.shouldIntercept("httpsx://tracker.example/pixel.gif"))
        assertFalse(BrowserServiceWorker.shouldIntercept("https:tracker.example"))
    }

    @Test
    fun `nothing after the scheme is not a request to route`() {
        assertFalse(BrowserServiceWorker.shouldIntercept("https://"))
        assertFalse(BrowserServiceWorker.shouldIntercept("https://   "))
    }

    @Test
    fun `a missing or blank address is left alone`() {
        assertFalse(BrowserServiceWorker.shouldIntercept(null))
        assertFalse(BrowserServiceWorker.shouldIntercept(""))
        assertFalse(BrowserServiceWorker.shouldIntercept("   "))
    }
}
