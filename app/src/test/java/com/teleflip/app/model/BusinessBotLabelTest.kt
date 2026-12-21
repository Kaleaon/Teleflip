package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BusinessBotLabelTest {
    @Test
    fun noBusinessBotRendersNothing() {
        assertNull(BusinessBotLabel.metaSuffix(0L))
        assertNull(BusinessBotLabel.contentDescription(0L))
        assertNull(BusinessBotLabel.metaSuffix(-1L))
    }

    @Test
    fun businessBotIsNamed() {
        assertEquals(
            " · via business bot",
            BusinessBotLabel.metaSuffix(123456789L),
        )
        assertEquals(
            "sent via a business bot",
            BusinessBotLabel.contentDescription(123456789L),
        )
    }

    @Test
    fun noManageBarRendersNothing() {
        assertNull(BusinessBotLabel.metaSuffix(false))
        assertNull(BusinessBotLabel.contentDescription(false))
    }

    @Test
    fun pausedBotRendersSuffixAndSpokenForm() {
        assertEquals(" · business bot paused", BusinessBotLabel.pausedMetaSuffix(true))
        assertEquals("business bot paused", BusinessBotLabel.pausedContentDescription(true))
        assertNull(BusinessBotLabel.pausedMetaSuffix(false))
        assertNull(BusinessBotLabel.pausedContentDescription(false))
    }

    @Test
    fun cannotReplyBotRendersSuffixAndSpokenForm() {
        assertEquals(" · business bot can't reply", BusinessBotLabel.cannotReplyMetaSuffix(true))
        assertEquals("business bot can't reply", BusinessBotLabel.cannotReplyContentDescription(true))
        assertNull(BusinessBotLabel.cannotReplyMetaSuffix(false))
        assertNull(BusinessBotLabel.cannotReplyContentDescription(false))
    }

    @Test
    fun manageBarRendersSuffixAndSpokenForm() {
        assertEquals(
            " · business bot",
            BusinessBotLabel.metaSuffix(true),
        )
        assertEquals(
            "has business bot",
            BusinessBotLabel.contentDescription(true),
        )
    }
}
