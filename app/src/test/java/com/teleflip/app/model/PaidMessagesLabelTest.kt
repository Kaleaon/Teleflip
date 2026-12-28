package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PaidMessagesLabelTest {
    @Test
    fun paidGroupShowsCostSuffixAndSpokenWarning() {
        assertEquals(
            " · 1 star/message",
            PaidMessagesLabel.metaSuffix(1L).resolveForTest(),
        )
        assertEquals(
            "sending a message here costs 1 Telegram Star",
            PaidMessagesLabel.contentDescription(1L).resolveForTest(),
        )
        assertEquals(
            " · 25 stars/message",
            PaidMessagesLabel.metaSuffix(25L).resolveForTest(),
        )
        assertEquals(
            "sending a message here costs 25 Telegram Stars",
            PaidMessagesLabel.contentDescription(25L).resolveForTest(),
        )
    }

    @Test
    fun partnerPayingToReachUsShowsIncomingPrice() {
        assertEquals(
            " · pays 1 star/message to reach you",
            PaidMessagesLabel.incomingMetaSuffix(1L).resolveForTest(),
        )
        assertEquals(
            "this person pays 1 Telegram Star per message sent to you",
            PaidMessagesLabel.incomingContentDescription(1L).resolveForTest(),
        )
        assertEquals(
            " · pays 7 stars/message to reach you",
            PaidMessagesLabel.incomingMetaSuffix(7L).resolveForTest(),
        )
        assertEquals(
            "this person pays 7 Telegram Stars per message sent to you",
            PaidMessagesLabel.incomingContentDescription(7L).resolveForTest(),
        )
        assertNull(PaidMessagesLabel.incomingMetaSuffix(0L).resolveForTest())
        assertNull(PaidMessagesLabel.incomingContentDescription(0L).resolveForTest())
        assertNull(PaidMessagesLabel.incomingMetaSuffix(-1L).resolveForTest())
        assertNull(PaidMessagesLabel.incomingContentDescription(-1L).resolveForTest())
    }

    @Test
    fun freeGroupRendersNothing() {
        assertNull(PaidMessagesLabel.metaSuffix(0L).resolveForTest())
        assertNull(PaidMessagesLabel.contentDescription(0L).resolveForTest())
        assertNull(PaidMessagesLabel.metaSuffix(-1L).resolveForTest())
        assertNull(PaidMessagesLabel.contentDescription(-1L).resolveForTest())
    }
}
