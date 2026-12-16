// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.browser

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BrowserFormResubmissionTest {
    @Test
    fun `don't send again is first in the menu`() {
        assertEquals(BrowserFormResubmission.Choice.DONT_SEND_AGAIN, BrowserFormResubmission.choices.first())
        assertEquals(BrowserFormResubmission.Choice.SEND_AGAIN, BrowserFormResubmission.choices.last())
        assertEquals(2, BrowserFormResubmission.choices.size)
    }

    @Test
    fun `the focused default does not resend`() {
        assertEquals(BrowserFormResubmission.Choice.DONT_SEND_AGAIN, BrowserFormResubmission.defaultChoice)
        assertFalse(BrowserFormResubmission.resends(BrowserFormResubmission.defaultChoice))
    }

    @Test
    fun `backing out of the question does not resend`() {
        assertEquals(BrowserFormResubmission.Choice.DONT_SEND_AGAIN, BrowserFormResubmission.choiceForCancel())
        assertFalse(BrowserFormResubmission.resends(BrowserFormResubmission.choiceForCancel()))
    }

    @Test
    fun `only choosing send again resends`() {
        assertTrue(BrowserFormResubmission.resends(BrowserFormResubmission.Choice.SEND_AGAIN))
        assertFalse(BrowserFormResubmission.resends(BrowserFormResubmission.Choice.DONT_SEND_AGAIN))
    }

    @Test
    fun `the question is asked only while the browser is there`() {
        assertTrue(BrowserFormResubmission.shouldAsk(activityGone = false))
        assertFalse(BrowserFormResubmission.shouldAsk(activityGone = true))
    }

    @Test
    fun `send again resends only while the browser is there`() {
        assertTrue(
            BrowserFormResubmission.shouldResend(
                activityGone = false,
                choice = BrowserFormResubmission.Choice.SEND_AGAIN,
            ),
        )
        assertFalse(
            BrowserFormResubmission.shouldResend(
                activityGone = true,
                choice = BrowserFormResubmission.Choice.SEND_AGAIN,
            ),
        )
    }

    @Test
    fun `not sending never resends, gone or not`() {
        assertFalse(
            BrowserFormResubmission.shouldResend(
                activityGone = false,
                choice = BrowserFormResubmission.Choice.DONT_SEND_AGAIN,
            ),
        )
        assertFalse(
            BrowserFormResubmission.shouldResend(
                activityGone = true,
                choice = BrowserFormResubmission.choiceForCancel(),
            ),
        )
    }

    @Test
    fun `menu positions name their choices in order`() {
        assertEquals(BrowserFormResubmission.Choice.DONT_SEND_AGAIN, BrowserFormResubmission.choiceAt(0))
        assertEquals(BrowserFormResubmission.Choice.SEND_AGAIN, BrowserFormResubmission.choiceAt(1))
    }

    @Test
    fun `an out of range menu position falls back to not sending`() {
        assertEquals(BrowserFormResubmission.Choice.DONT_SEND_AGAIN, BrowserFormResubmission.choiceAt(2))
        assertEquals(BrowserFormResubmission.Choice.DONT_SEND_AGAIN, BrowserFormResubmission.choiceAt(-1))
    }
}
