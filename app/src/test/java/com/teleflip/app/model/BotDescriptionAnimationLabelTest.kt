package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotDescriptionAnimationLabelTest {
    @Test
    fun botWithDescriptionAnimationShowsSuffixAndSpokenForm() {
        assertEquals(" · bot has description animation", BotDescriptionAnimationLabel.metaSuffix(true))
        assertEquals("bot has description animation", BotDescriptionAnimationLabel.contentDescription(true))
    }

    @Test
    fun unknownOrNoAnimationRendersNothing() {
        assertNull(BotDescriptionAnimationLabel.metaSuffix(false))
        assertNull(BotDescriptionAnimationLabel.contentDescription(false))
    }
}
