package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotTopicCreationLabelTest {
    @Test
    fun topicCreatingBotShowsSuffixAndSpokenHint() {
        assertEquals(" · bot allows topic creation", BotTopicCreationLabel.metaSuffix(true).resolveForTest())
        assertEquals("bot allows topic creation", BotTopicCreationLabel.contentDescription(true).resolveForTest())
    }

    @Test
    fun unknownOrOrdinaryBotRendersNothing() {
        assertNull(BotTopicCreationLabel.metaSuffix(false).resolveForTest())
        assertNull(BotTopicCreationLabel.contentDescription(false).resolveForTest())
    }
}
