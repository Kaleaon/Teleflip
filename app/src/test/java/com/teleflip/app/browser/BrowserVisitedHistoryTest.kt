// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserVisitedHistoryTest {
    private val home = "https://example.com/app"

    @Test
    fun `a same origin route change is recorded`() {
        assertTrue(BrowserVisitedHistory.shouldRecord("https://example.com/app/inbox", false, home, null))
    }

    @Test
    fun `a hash route change is recorded`() {
        assertTrue(BrowserVisitedHistory.shouldRecord("https://example.com/app#/inbox", false, home, null))
    }

    @Test
    fun `a reload is not recorded again`() {
        assertFalse(BrowserVisitedHistory.shouldRecord("https://example.com/app/inbox", true, home, null))
    }

    @Test
    fun `the page already recorded is not recorded again`() {
        assertFalse(BrowserVisitedHistory.shouldRecord(home, false, home, null))
    }

    @Test
    fun `a navigation still loading is left to its finish`() {
        val loading = "https://example.com/other"
        assertFalse(BrowserVisitedHistory.shouldRecord(loading, false, home, loading))
    }

    @Test
    fun `a move to another origin is a load not a route change`() {
        assertFalse(BrowserVisitedHistory.shouldRecord("https://other.example.net/app", false, home, null))
        assertFalse(BrowserVisitedHistory.shouldRecord("http://example.com/app/inbox", false, home, null))
        assertFalse(BrowserVisitedHistory.shouldRecord("https://example.com:8443/app/inbox", false, home, null))
    }

    @Test
    fun `scheme and host case do not break the origin match`() {
        assertTrue(BrowserVisitedHistory.shouldRecord("HTTPS://EXAMPLE.COM/app/inbox", false, home, null))
    }

    @Test
    fun `non web urls are never recorded`() {
        assertFalse(BrowserVisitedHistory.shouldRecord("about:blank", false, home, null))
        assertFalse(BrowserVisitedHistory.shouldRecord("data:text/html,hi", false, home, null))
        assertFalse(BrowserVisitedHistory.shouldRecord("view-source:https://example.com/app", false, home, null))
        assertFalse(BrowserVisitedHistory.shouldRecord("file:///sdcard/page.html", false, home, null))
    }

    @Test
    fun `a missing or blank url is never recorded`() {
        assertFalse(BrowserVisitedHistory.shouldRecord(null, false, home, null))
        assertFalse(BrowserVisitedHistory.shouldRecord("", false, home, null))
        assertFalse(BrowserVisitedHistory.shouldRecord("   ", false, home, null))
    }

    @Test
    fun `before any page finishes nothing is recorded here`() {
        assertFalse(BrowserVisitedHistory.shouldRecord("https://example.com/app/inbox", false, null, home))
    }

    @Test
    fun `a dotless host would be stored as a search so it is refused`() {
        val local = "http://intranet/app"
        assertFalse(BrowserVisitedHistory.shouldRecord("http://intranet/app/inbox", false, local, null))
    }

    @Test
    fun `spaces and control characters are refused`() {
        assertFalse(BrowserVisitedHistory.shouldRecord("https://example.com/app/in box", false, home, null))
        assertFalse(BrowserVisitedHistory.shouldRecord("https://example.com/app/\u0000inbox", false, home, null))
    }

    @Test
    fun `the controller records a route once after its page finishes`() {
        val controller = BrowserVisitedHistoryController()
        controller.onPageStarted(home)
        assertFalse(controller.onUpdateVisitedHistory(home, false))
        controller.onPageFinished(home)
        assertTrue(controller.onUpdateVisitedHistory("https://example.com/app/inbox", false))
        assertFalse(controller.onUpdateVisitedHistory("https://example.com/app/inbox", false))
        assertFalse(controller.onUpdateVisitedHistory("https://example.com/app/inbox", true))
        assertTrue(controller.onUpdateVisitedHistory(home, false))
    }
}
