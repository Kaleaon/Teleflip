// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    @Test
    fun `go back is first and the default`() {
        assertEquals(BrowserSafeBrowsingHit.Choice.GO_BACK, BrowserSafeBrowsingHit.choices.first())
        assertEquals(BrowserSafeBrowsingHit.Choice.GO_BACK, BrowserSafeBrowsingHit.defaultChoice)
    }

    @Test
    fun `backing out of the warning goes back`() {
        assertEquals(BrowserSafeBrowsingHit.Choice.GO_BACK, BrowserSafeBrowsingHit.choiceForCancel())
        assertFalse(BrowserSafeBrowsingHit.proceeds(BrowserSafeBrowsingHit.choiceForCancel()))
    }

    @Test
    fun `only visit anyway lets the page load`() {
        assertTrue(BrowserSafeBrowsingHit.proceeds(BrowserSafeBrowsingHit.Choice.VISIT_ANYWAY))
        assertFalse(BrowserSafeBrowsingHit.proceeds(BrowserSafeBrowsingHit.Choice.GO_BACK))
    }

    @Test
    fun `a hit is asked only while the browser is still there`() {
        assertTrue(BrowserSafeBrowsingHit.shouldAsk(activityGone = false))
        assertFalse(BrowserSafeBrowsingHit.shouldAsk(activityGone = true))
    }

    @Test
    fun `visit anyway loads only while the browser is still there`() {
        assertTrue(
            BrowserSafeBrowsingHit.shouldProceed(
                activityGone = false,
                choice = BrowserSafeBrowsingHit.Choice.VISIT_ANYWAY,
            ),
        )
        assertFalse(
            BrowserSafeBrowsingHit.shouldProceed(
                activityGone = true,
                choice = BrowserSafeBrowsingHit.Choice.VISIT_ANYWAY,
            ),
        )
    }

    @Test
    fun `go back never loads, gone or not`() {
        assertFalse(
            BrowserSafeBrowsingHit.shouldProceed(
                activityGone = false,
                choice = BrowserSafeBrowsingHit.Choice.GO_BACK,
            ),
        )
        assertFalse(
            BrowserSafeBrowsingHit.shouldProceed(
                activityGone = true,
                choice = BrowserSafeBrowsingHit.Choice.GO_BACK,
            ),
        )
    }

    @Test
    fun `a menu position out of range is the safe default`() {
        assertEquals(BrowserSafeBrowsingHit.Choice.GO_BACK, BrowserSafeBrowsingHit.choiceAt(0))
        assertEquals(BrowserSafeBrowsingHit.Choice.VISIT_ANYWAY, BrowserSafeBrowsingHit.choiceAt(1))
        assertEquals(BrowserSafeBrowsingHit.Choice.GO_BACK, BrowserSafeBrowsingHit.choiceAt(2))
        assertEquals(BrowserSafeBrowsingHit.Choice.GO_BACK, BrowserSafeBrowsingHit.choiceAt(-1))
    }
}
