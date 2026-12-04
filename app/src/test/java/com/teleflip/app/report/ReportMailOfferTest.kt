// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.report

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReportMailOfferTest {
    private fun report(
        id: String = "r1",
        kind: ReportKind = ReportKind.CRASH,
        component: String = "MainActivity",
    ): BugReport =
        BugReport(
            id = id,
            epochMs = 1_700_000_000_000L,
            kind = kind,
            component = component,
            message = "boom",
            stackTrace = null,
            logTail = emptyList(),
            appVersion = "1.1.1",
            appVersionCode = 12,
            deviceModel = "Test",
            deviceApi = 27,
        )

    @Test
    fun testShouldOfferFalseWhenNothingQueued() {
        assertFalse(ReportMailOffer.shouldOffer(0, 0L, 1_700_000_000_000L))
    }

    @Test
    fun testShouldOfferTrueWhenNeverOffered() {
        assertTrue(ReportMailOffer.shouldOffer(2, 0L, 1_700_000_000_000L))
    }

    @Test
    fun testShouldOfferFalseInsideCooldown() {
        val now = 1_700_000_000_000L
        assertFalse(
            ReportMailOffer.shouldOffer(
                1,
                now - 60L * 60L * 1000L,
                now,
            ),
        )
    }

    @Test
    fun testShouldOfferTrueAfterCooldown() {
        val now = 1_700_000_000_000L
        assertTrue(
            ReportMailOffer.shouldOffer(
                1,
                now - 25L * 60L * 60L * 1000L,
                now,
            ),
        )
    }

    @Test
    fun testShouldOfferTrueExactlyAtCooldown() {
        val now = 1_700_000_000_000L
        assertTrue(
            ReportMailOffer.shouldOffer(
                1,
                now - ReportMailOffer.OFFER_COOLDOWN_MS,
                now,
            ),
        )
    }

    @Test
    fun testShouldOfferFalseWhenClockWentBackwards() {
        val now = 1_700_000_000_000L
        assertFalse(ReportMailOffer.shouldOffer(1, now + 1000L, now))
    }

    @Test
    fun testNextToSendEmptyIsNull() {
        assertNull(ReportMailOffer.nextToSend(emptyList()))
    }

    @Test
    fun testNextToSendIsOldest() {
        val first = report(id = "old")
        val second = report(id = "new", kind = ReportKind.ERROR)
        assertEquals("old", ReportMailOffer.nextToSend(listOf(first, second))?.id)
    }

    @Test
    fun testOfferTextEmptyIsEmpty() {
        assertEquals("", ReportMailOffer.offerText(emptyList()))
    }

    @Test
    fun testOfferTextSingularNamesOldest() {
        val text = ReportMailOffer.offerText(listOf(report()))
        assertTrue(text.contains("1 unsent bug report is waiting"))
        assertTrue(text.contains("CRASH in MainActivity"))
    }

    @Test
    fun testOfferTextPluralNamesOldest() {
        val text =
            ReportMailOffer.offerText(
                listOf(
                    report(id = "a", kind = ReportKind.ERROR, component = "TelegramManager"),
                    report(id = "b"),
                ),
            )
        assertTrue(text.contains("2 unsent bug reports are waiting"))
        assertTrue(text.contains("ERROR in TelegramManager"))
    }
}
