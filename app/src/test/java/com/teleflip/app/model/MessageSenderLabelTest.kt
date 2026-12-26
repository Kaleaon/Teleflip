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
        assertNull(MessageSenderLabel.metaSuffix(false))
        assertNull(MessageSenderLabel.contentDescription(false))
        assertNull(MessageSenderLabel.metaSuffix(false, "FlipPhone Daily"))
        assertNull(MessageSenderLabel.contentDescription(false, "FlipPhone Daily"))
    }

    @Test
    fun activeSenderNameAppearsInSuffixAndContentDescription() {
        assertEquals(
            " · send as FlipPhone Daily",
            MessageSenderLabel.metaSuffix(true, "FlipPhone Daily").resolveForTest(),
        )
        assertEquals(
            "sending as FlipPhone Daily",
            MessageSenderLabel.contentDescription(true, "FlipPhone Daily").resolveForTest(),
        )
        assertEquals(
            " · send as",
            MessageSenderLabel.metaSuffix(true, "   ").resolveForTest(),
        )
        assertEquals(
            "send-as identity set",
            MessageSenderLabel.contentDescription(true, "   ").resolveForTest(),
        )
    }
}
