package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WelcomeMessagesLabelTest {
    @Test
    fun plainChatRendersNothing() {
        assertNull(WelcomeMessagesLabel.metaSuffix(false).resolveForTest())
        assertNull(WelcomeMessagesLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun countRendersOnlyWhenKnown() {
        assertNull(WelcomeMessagesLabel.countMetaSuffix(0).resolveForTest())
        assertNull(WelcomeMessagesLabel.countContentDescription(0).resolveForTest())
        assertEquals(" \u00b7 1 welcome message", WelcomeMessagesLabel.countMetaSuffix(1).resolveForTest())
        assertEquals("has 1 welcome message", WelcomeMessagesLabel.countContentDescription(1).resolveForTest())
        assertEquals(" \u00b7 3 welcome messages", WelcomeMessagesLabel.countMetaSuffix(3).resolveForTest())
        assertEquals("has 3 welcome messages", WelcomeMessagesLabel.countContentDescription(3).resolveForTest())
    }

    @Test
    fun welcomeChatRendersSuffixAndSpokenForm() {
        assertEquals(
            " · welcome messages",
            WelcomeMessagesLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "has welcome messages",
            WelcomeMessagesLabel.contentDescription(true).resolveForTest(),
        )
    }
}
