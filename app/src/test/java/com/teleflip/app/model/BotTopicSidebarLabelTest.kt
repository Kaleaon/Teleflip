package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotTopicSidebarLabelTest {
    @Test
    fun topicSidebarBotShowsSuffixAndSpokenHint() {
        assertEquals(" · has topic sidebar", BotTopicSidebarLabel.metaSuffix(true))
        assertEquals("has topic sidebar", BotTopicSidebarLabel.contentDescription(true))
    }

    @Test
    fun unknownOrOrdinaryBotRendersNothing() {
        assertNull(BotTopicSidebarLabel.metaSuffix(false))
        assertNull(BotTopicSidebarLabel.contentDescription(false))
    }
}
