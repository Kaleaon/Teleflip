package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotInlinePlaceholderLabelTest {
    @Test
    fun inlineBotShowsPlaceholderSuffixAndSpokenHint() {
        assertEquals(" \u00b7 inline: Search GIFs", BotInlinePlaceholderLabel.metaSuffix("Search GIFs").resolveForTest())
        assertEquals("inline: Search GIFs", BotInlinePlaceholderLabel.contentDescription(" Search  GIFs ").resolveForTest())
        assertEquals("Search GIFs", BotInlinePlaceholderLabel.normalize(" Search\nGIFs "))
    }

    @Test
    fun unknownOrBlankPlaceholderRendersNothing() {
        assertNull(BotInlinePlaceholderLabel.metaSuffix("").resolveForTest())
        assertNull(BotInlinePlaceholderLabel.contentDescription("  ").resolveForTest())
        assertEquals("", BotInlinePlaceholderLabel.normalize(null))
        assertEquals("", BotInlinePlaceholderLabel.normalize(" \t "))
    }
}
