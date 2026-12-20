package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotEmojiStatusLabelTest {
    @Test
    fun canManageShowsSuffixAndSpokenHint() {
        assertEquals(" · bot can manage emoji status", BotEmojiStatusLabel.metaSuffix(true))
        assertEquals("bot can manage emoji status", BotEmojiStatusLabel.contentDescription(true))
    }

    @Test
    fun unknownOrOrdinaryBotRendersNothing() {
        assertNull(BotEmojiStatusLabel.metaSuffix(false))
        assertNull(BotEmojiStatusLabel.contentDescription(false))
    }
}
