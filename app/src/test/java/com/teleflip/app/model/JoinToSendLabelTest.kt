package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JoinToSendLabelTest {
    @Test
    fun joinToSendShowsSuffixAndSpokenHint() {
        assertEquals(
            " \u00b7 join to send",
            JoinToSendLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "you must join before sending messages",
            JoinToSendLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun ordinaryChatRendersNothing() {
        assertNull(JoinToSendLabel.metaSuffix(false).resolveForTest())
        assertNull(JoinToSendLabel.contentDescription(false).resolveForTest())
    }
}
