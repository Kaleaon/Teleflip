package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotShortDescriptionLabelTest {
    @Test
    fun botWithDescriptionShowsSuffixAndSpokenForm() {
        assertEquals(" · bot description: Search GIFs inline", BotShortDescriptionLabel.metaSuffix("Search GIFs inline").resolveForTest())
        assertEquals("bot description: Search GIFs inline", BotShortDescriptionLabel.contentDescription(" Search  GIFs\ninline ").resolveForTest())
        assertEquals("Search GIFs inline", BotShortDescriptionLabel.normalize(" Search  GIFs\ninline "))
    }

    @Test
    fun unknownOrBlankDescriptionRendersNothing() {
        assertNull(BotShortDescriptionLabel.metaSuffix("").resolveForTest())
        assertNull(BotShortDescriptionLabel.contentDescription("  ").resolveForTest())
        assertEquals("", BotShortDescriptionLabel.normalize(null))
        assertEquals("", BotShortDescriptionLabel.normalize(" \t "))
    }
}
