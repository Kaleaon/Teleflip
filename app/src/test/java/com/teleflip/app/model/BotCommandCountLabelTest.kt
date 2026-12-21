package com.teleflip.app.model

import org.drinkless.tdlib.TdApi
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
    fun groupCountSumsCommandsAcrossBots() {
        val groups =
            arrayOf(
                TdApi.BotCommands(
                    1L,
                    arrayOf(TdApi.BotCommand("start", "", false), TdApi.BotCommand("help", "", false)),
                ),
                TdApi.BotCommands(2L, arrayOf(TdApi.BotCommand("roll", "", false))),
                TdApi.BotCommands(3L, emptyArray()),
            )
        assertEquals(3, BotCommandCountLabel.groupCount(groups))
        assertEquals(0, BotCommandCountLabel.groupCount(emptyArray()))
        assertEquals(0, BotCommandCountLabel.groupCount(null))
    }

    @Test
    fun unknownOrNoCommandsRendersNothing() {
        assertNull(BotCommandCountLabel.metaSuffix(0))
        assertNull(BotCommandCountLabel.contentDescription(-1))
    }
}
