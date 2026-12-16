// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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

    @Test
    fun `backing out of either step cancels, never signs in`() {
        assertEquals(BrowserHttpAuth.Choice.CANCEL, BrowserHttpAuth.choiceForCancel())
        assertFalse(BrowserHttpAuth.proceeds(BrowserHttpAuth.choiceForCancel()))
    }

    @Test
    fun `only sign in sends the credentials`() {
        assertTrue(BrowserHttpAuth.proceeds(BrowserHttpAuth.Choice.SIGN_IN))
        assertFalse(BrowserHttpAuth.proceeds(BrowserHttpAuth.Choice.CANCEL))
    }

    @Test
    fun `the username step is asked only while the browser is still there`() {
        assertTrue(BrowserHttpAuth.shouldAsk(activityGone = false))
        assertFalse(BrowserHttpAuth.shouldAsk(activityGone = true))
    }

    @Test
    fun `the password step is asked only while the browser is still there`() {
        // The same gate guards the second step: leaving after
        // the username cancels instead of asking for a password
        // on a dead screen.
        assertTrue(BrowserHttpAuth.shouldAsk(activityGone = false))
        assertFalse(BrowserHttpAuth.shouldAsk(activityGone = true))
    }

    @Test
    fun `sign in sends the credentials only while the browser is still there`() {
        assertTrue(
            BrowserHttpAuth.shouldProceed(
                activityGone = false,
                choice = BrowserHttpAuth.Choice.SIGN_IN,
            ),
        )
        assertFalse(
            BrowserHttpAuth.shouldProceed(
                activityGone = true,
                choice = BrowserHttpAuth.Choice.SIGN_IN,
            ),
        )
    }

    @Test
    fun `cancel never sends the credentials, gone or not`() {
        assertFalse(
            BrowserHttpAuth.shouldProceed(
                activityGone = false,
                choice = BrowserHttpAuth.Choice.CANCEL,
            ),
        )
        assertFalse(
            BrowserHttpAuth.shouldProceed(
                activityGone = true,
                choice = BrowserHttpAuth.Choice.CANCEL,
            ),
        )
        assertFalse(
            BrowserHttpAuth.shouldProceed(
                activityGone = false,
                choice = BrowserHttpAuth.choiceForCancel(),
            ),
        )
        assertFalse(
            BrowserHttpAuth.shouldProceed(
                activityGone = true,
                choice = BrowserHttpAuth.choiceForCancel(),
            ),
        )
    }
}
