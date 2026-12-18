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
    fun freeGroupRendersNothing() {
        assertNull(PaidMessagesLabel.metaSuffix(0L))
        assertNull(PaidMessagesLabel.contentDescription(0L))
        assertNull(PaidMessagesLabel.metaSuffix(-1L))
        assertNull(PaidMessagesLabel.contentDescription(-1L))
    }
}
