package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WelcomeMessagesLabelTest {
    @Test
    fun plainChatRendersNothing() {
        assertNull(WelcomeMessagesLabel.metaSuffix(false))
        assertNull(WelcomeMessagesLabel.contentDescription(false))
    }

    @Test
    fun welcomeChatRendersSuffixAndSpokenForm() {
        assertEquals(
            " · welcome messages",
            WelcomeMessagesLabel.metaSuffix(true),
        )
        assertEquals(
            "has welcome messages",
            WelcomeMessagesLabel.contentDescription(true),
        )
    }
}
