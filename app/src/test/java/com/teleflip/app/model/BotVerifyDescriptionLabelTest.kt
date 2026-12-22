package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotVerifyDescriptionLabelTest {
    @Test
    fun allowedBotShowsSuffixAndSpokenHint() {
        assertEquals(" \u00b7 bot can set verification description", BotVerifyDescriptionLabel.metaSuffix(true))
        assertEquals("bot can set verification description", BotVerifyDescriptionLabel.contentDescription(true))
    }

    @Test
    fun unknownOrNotAllowedBotShowsNothing() {
        assertNull(BotVerifyDescriptionLabel.metaSuffix(false))
        assertNull(BotVerifyDescriptionLabel.contentDescription(false))
    }
}
