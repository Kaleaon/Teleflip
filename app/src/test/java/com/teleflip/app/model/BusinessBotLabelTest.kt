package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BusinessBotLabelTest {
    @Test
    fun noBusinessBotRendersNothing() {
        assertNull(BusinessBotLabel.metaSuffix(0L).resolveForTest())
        assertNull(BusinessBotLabel.contentDescription(0L).resolveForTest())
        assertNull(BusinessBotLabel.metaSuffix(-1L).resolveForTest())
    }

    @Test
    fun businessBotIsNamed() {
        assertEquals(
            " · via business bot",
            BusinessBotLabel.metaSuffix(123456789L).resolveForTest(),
        )
        assertEquals(
            "sent via a business bot",
            BusinessBotLabel.contentDescription(123456789L).resolveForTest(),
        )
    }

    @Test
    fun noManageBarRendersNothing() {
        assertNull(BusinessBotLabel.metaSuffix(false).resolveForTest())
        assertNull(BusinessBotLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun pausedBotRendersSuffixAndSpokenForm() {
        assertEquals(" · business bot paused", BusinessBotLabel.pausedMetaSuffix(true).resolveForTest())
        assertEquals("business bot paused", BusinessBotLabel.pausedContentDescription(true).resolveForTest())
        assertNull(BusinessBotLabel.pausedMetaSuffix(false).resolveForTest())
        assertNull(BusinessBotLabel.pausedContentDescription(false).resolveForTest())
    }

    @Test
    fun cannotReplyBotRendersSuffixAndSpokenForm() {
        assertEquals(" · business bot can't reply", BusinessBotLabel.cannotReplyMetaSuffix(true).resolveForTest())
        assertEquals("business bot can't reply", BusinessBotLabel.cannotReplyContentDescription(true).resolveForTest())
        assertNull(BusinessBotLabel.cannotReplyMetaSuffix(false).resolveForTest())
        assertNull(BusinessBotLabel.cannotReplyContentDescription(false).resolveForTest())
    }

    @Test
    fun manageBarRendersSuffixAndSpokenForm() {
        assertEquals(
            " · business bot",
            BusinessBotLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "has business bot",
            BusinessBotLabel.contentDescription(true).resolveForTest(),
        )
    }
}
