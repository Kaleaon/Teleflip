package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MessageSenderLabelTest {
    @Test
    fun sendAsChoiceIsMarked() {
        assertEquals(
            " · send as",
            MessageSenderLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "send-as identity set",
            MessageSenderLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun noSendAsChoiceRendersNothing() {
        assertNull(MessageSenderLabel.metaSuffix(false).resolveForTest())
        assertNull(MessageSenderLabel.contentDescription(false).resolveForTest())
    }
}
