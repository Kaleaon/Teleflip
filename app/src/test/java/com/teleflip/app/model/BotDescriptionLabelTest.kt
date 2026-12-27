package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotDescriptionLabelTest {
    @Test
    fun botWithDescriptionShowsSuffixAndSpokenForm() {
        assertEquals(" · bot long description: Search GIFs", BotDescriptionLabel.metaSuffix("Search GIFs").resolveForTest())
        assertEquals("bot long description: Search GIFs inline", BotDescriptionLabel.contentDescription(" Search  GIFs\ninline ").resolveForTest())
        assertEquals("Search GIFs inline", BotDescriptionLabel.normalize(" Search  GIFs\ninline "))
    }

    @Test
    fun unknownOrBlankDescriptionRendersNothing() {
        assertNull(BotDescriptionLabel.metaSuffix("").resolveForTest())
        assertNull(BotDescriptionLabel.contentDescription("  ").resolveForTest())
        assertEquals("", BotDescriptionLabel.normalize(null))
        assertEquals("", BotDescriptionLabel.normalize(" \t "))
    }
}
