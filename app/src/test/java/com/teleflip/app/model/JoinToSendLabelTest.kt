package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class JoinToSendLabelTest {
    @Test
    fun joinToSendShowsSuffixAndSpokenHint() {
        assertEquals(
            " \u00b7 join to send",
            JoinToSendLabel.metaSuffix(true),
        )
        assertEquals(
            "you must join before sending messages",
            JoinToSendLabel.contentDescription(true),
        )
    }

    @Test
    fun ordinaryChatRendersNothing() {
        assertNull(JoinToSendLabel.metaSuffix(false))
        assertNull(JoinToSendLabel.contentDescription(false))
    }
}
