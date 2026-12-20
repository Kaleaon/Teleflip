package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotShortDescriptionLabelTest {
    @Test
    fun botWithDescriptionShowsSuffixAndSpokenForm() {
        assertEquals(" · bot description: Search GIFs inline", BotShortDescriptionLabel.metaSuffix("Search GIFs inline"))
        assertEquals("bot description: Search GIFs inline", BotShortDescriptionLabel.contentDescription(" Search  GIFs\ninline "))
        assertEquals("Search GIFs inline", BotShortDescriptionLabel.normalize(" Search  GIFs\ninline "))
    }

    @Test
    fun unknownOrBlankDescriptionRendersNothing() {
        assertNull(BotShortDescriptionLabel.metaSuffix(""))
        assertNull(BotShortDescriptionLabel.contentDescription("  "))
        assertEquals("", BotShortDescriptionLabel.normalize(null))
        assertEquals("", BotShortDescriptionLabel.normalize(" \t "))
    }
}
