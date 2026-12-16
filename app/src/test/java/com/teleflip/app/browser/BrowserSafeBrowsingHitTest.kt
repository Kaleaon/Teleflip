// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Test

class BrowserSafeBrowsingHitTest {
    @Test
    fun `malware value names malware`() {
        assertEquals(BrowserSafeBrowsingHit.Threat.MALWARE, BrowserSafeBrowsingHit.threatFor(1))
    }

    @Test
    fun `phishing value names phishing`() {
        assertEquals(BrowserSafeBrowsingHit.Threat.PHISHING, BrowserSafeBrowsingHit.threatFor(2))
    }

    @Test
    fun `unwanted software value names unwanted software`() {
        assertEquals(BrowserSafeBrowsingHit.Threat.UNWANTED_SOFTWARE, BrowserSafeBrowsingHit.threatFor(3))
    }

    @Test
    fun `billing value names billing`() {
        assertEquals(BrowserSafeBrowsingHit.Threat.BILLING, BrowserSafeBrowsingHit.threatFor(4))
    }

    @Test
    fun `unknown value reads as the plain warning`() {
        assertEquals(BrowserSafeBrowsingHit.Threat.UNKNOWN, BrowserSafeBrowsingHit.threatFor(0))
    }

    @Test
    fun `a future threat value still warns, never waves through`() {
        assertEquals(BrowserSafeBrowsingHit.Threat.UNKNOWN, BrowserSafeBrowsingHit.threatFor(99))
        assertEquals(BrowserSafeBrowsingHit.Threat.UNKNOWN, BrowserSafeBrowsingHit.threatFor(-1))
    }
}
