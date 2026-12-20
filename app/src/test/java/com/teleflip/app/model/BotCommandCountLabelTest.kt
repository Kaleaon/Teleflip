package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotCommandCountLabelTest {
    @Test
    fun botWithCommandsShowsSuffixAndSpokenForm() {
        assertEquals(" · 1 bot command", BotCommandCountLabel.metaSuffix(1))
        assertEquals("12 bot commands", BotCommandCountLabel.contentDescription(12))
    }

    @Test
    fun unknownOrNoCommandsRendersNothing() {
        assertNull(BotCommandCountLabel.metaSuffix(0))
        assertNull(BotCommandCountLabel.contentDescription(-1))
    }
}
