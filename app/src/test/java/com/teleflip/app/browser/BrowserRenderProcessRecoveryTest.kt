// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BrowserRenderProcessRecoveryTest {
    @Test
    fun testFirstDeathReloadsTheCurrentPage() {
        val decision =
            BrowserRenderProcessRecovery.decide(
                currentUrl = "https://example.com/page",
                errorUrl = null,
                fallbackUrl = "https://example.com/",
                lastFailedUrl = null,
                consecutiveFailures = 0,
            )
        assertEquals(BrowserRenderProcessRecovery.Action.RELOAD, decision.action)
        assertEquals("https://example.com/page", decision.url)
        assertEquals(1, decision.failureCount)
    }

    @Test
    fun testSecondDeathOnSamePageShowsErrorInsteadOfLooping() {
        val decision =
            BrowserRenderProcessRecovery.decide(
                currentUrl = "https://example.com/page",
                errorUrl = null,
                fallbackUrl = null,
                lastFailedUrl = "https://example.com/page",
                consecutiveFailures = 1,
            )
        assertEquals(BrowserRenderProcessRecovery.Action.SHOW_ERROR, decision.action)
        assertEquals("https://example.com/page", decision.url)
        assertEquals(2, decision.failureCount)
    }

    @Test
    fun testDeathOnADifferentPageGetsItsOwnReload() {
        val decision =
            BrowserRenderProcessRecovery.decide(
                currentUrl = "https://example.com/other",
                errorUrl = null,
                fallbackUrl = null,
                lastFailedUrl = "https://example.com/page",
                consecutiveFailures = 2,
            )
        assertEquals(BrowserRenderProcessRecovery.Action.RELOAD, decision.action)
        assertEquals("https://example.com/other", decision.url)
        assertEquals(1, decision.failureCount)
    }

    @Test
    fun testErrorPageAddressWinsOverTheWebViewAddress() {
        val decision =
            BrowserRenderProcessRecovery.decide(
                currentUrl = "https://example.com/failed",
                errorUrl = "https://example.com/failed",
                fallbackUrl = null,
                lastFailedUrl = null,
                consecutiveFailures = 0,
            )
        assertEquals(BrowserRenderProcessRecovery.Action.RELOAD, decision.action)
        assertEquals("https://example.com/failed", decision.url)
    }

    @Test
    fun testStartAddressCoversDeathBeforeFirstPageCommits() {
        val decision =
            BrowserRenderProcessRecovery.decide(
                currentUrl = null,
                errorUrl = null,
                fallbackUrl = "https://example.com/start",
                lastFailedUrl = null,
                consecutiveFailures = 0,
            )
        assertEquals(BrowserRenderProcessRecovery.Action.RELOAD, decision.action)
        assertEquals("https://example.com/start", decision.url)
    }

    @Test
    fun testNothingRestorableFallsBackToStartPage() {
        val decision =
            BrowserRenderProcessRecovery.decide(
                currentUrl = "about:blank",
                errorUrl = null,
                fallbackUrl = null,
                lastFailedUrl = "https://example.com/page",
                consecutiveFailures = 2,
            )
        assertEquals(BrowserRenderProcessRecovery.Action.START_PAGE, decision.action)
        assertNull(decision.url)
        assertEquals(0, decision.failureCount)
    }

    @Test
    fun testNonWebAddressesAreNeverRestored() {
        val decision =
            BrowserRenderProcessRecovery.decide(
                currentUrl = "file:///etc/passwd",
                errorUrl = "javascript:alert(1)",
                fallbackUrl = "https://example.com/start",
                lastFailedUrl = null,
                consecutiveFailures = 0,
            )
        assertEquals(BrowserRenderProcessRecovery.Action.RELOAD, decision.action)
        assertEquals("https://example.com/start", decision.url)
    }
}
