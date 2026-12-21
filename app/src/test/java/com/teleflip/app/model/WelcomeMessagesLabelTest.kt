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
    fun countRendersOnlyWhenKnown() {
        assertNull(WelcomeMessagesLabel.countMetaSuffix(0))
        assertNull(WelcomeMessagesLabel.countContentDescription(0))
        assertEquals(" \u00b7 1 welcome message", WelcomeMessagesLabel.countMetaSuffix(1))
        assertEquals("has 1 welcome message", WelcomeMessagesLabel.countContentDescription(1))
        assertEquals(" \u00b7 3 welcome messages", WelcomeMessagesLabel.countMetaSuffix(3))
        assertEquals("has 3 welcome messages", WelcomeMessagesLabel.countContentDescription(3))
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
