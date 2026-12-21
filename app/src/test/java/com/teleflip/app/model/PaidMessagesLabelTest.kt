package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PaidMessagesLabelTest {
    @Test
    fun paidGroupShowsCostSuffixAndSpokenWarning() {
        assertEquals(
            " · 1 star/message",
            PaidMessagesLabel.metaSuffix(1L),
        )
        assertEquals(
            "sending a message here costs 1 Telegram Star",
            PaidMessagesLabel.contentDescription(1L),
        )
        assertEquals(
            " · 25 stars/message",
            PaidMessagesLabel.metaSuffix(25L),
        )
        assertEquals(
            "sending a message here costs 25 Telegram Stars",
            PaidMessagesLabel.contentDescription(25L),
        )
    }

    @Test
    fun partnerPayingToReachUsShowsIncomingPrice() {
        assertEquals(
            " · pays 1 star/message to reach you",
            PaidMessagesLabel.incomingMetaSuffix(1L),
        )
        assertEquals(
            "this person pays 1 Telegram Star per message sent to you",
            PaidMessagesLabel.incomingContentDescription(1L),
        )
        assertEquals(
            " · pays 7 stars/message to reach you",
            PaidMessagesLabel.incomingMetaSuffix(7L),
        )
        assertEquals(
            "this person pays 7 Telegram Stars per message sent to you",
            PaidMessagesLabel.incomingContentDescription(7L),
        )
        assertNull(PaidMessagesLabel.incomingMetaSuffix(0L))
        assertNull(PaidMessagesLabel.incomingContentDescription(0L))
        assertNull(PaidMessagesLabel.incomingMetaSuffix(-1L))
        assertNull(PaidMessagesLabel.incomingContentDescription(-1L))
    }

    @Test
    fun freeGroupRendersNothing() {
        assertNull(PaidMessagesLabel.metaSuffix(0L))
        assertNull(PaidMessagesLabel.contentDescription(0L))
        assertNull(PaidMessagesLabel.metaSuffix(-1L))
        assertNull(PaidMessagesLabel.contentDescription(-1L))
    }
}
