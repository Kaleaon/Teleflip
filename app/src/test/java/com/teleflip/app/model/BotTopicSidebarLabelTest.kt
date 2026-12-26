package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotTopicSidebarLabelTest {
    @Test
    fun topicSidebarBotShowsSuffixAndSpokenHint() {
        assertEquals(" · has topic sidebar", BotTopicSidebarLabel.metaSuffix(true).resolveForTest())
        assertEquals("has topic sidebar", BotTopicSidebarLabel.contentDescription(true).resolveForTest())
    }

    @Test
    fun unknownOrOrdinaryBotRendersNothing() {
        assertNull(BotTopicSidebarLabel.metaSuffix(false).resolveForTest())
        assertNull(BotTopicSidebarLabel.contentDescription(false).resolveForTest())
    }
}
