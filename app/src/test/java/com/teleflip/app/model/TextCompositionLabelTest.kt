package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TextCompositionLabelTest {
    @Test
    fun metaSuffixMarksAiCompose() {
        assertEquals(
            " · AI compose",
            TextCompositionLabel.metaSuffix(true),
        )
    }

    @Test
    fun noCompositionRendersNothing() {
        assertNull(TextCompositionLabel.metaSuffix(false))
        assertNull(TextCompositionLabel.contentDescription(false))
    }

    @Test
    fun fixTextMarksAiFixesText() {
        assertEquals(" · AI fixes text", TextCompositionLabel.fixTextMetaSuffix(true))
        assertEquals("AI composition fixes text", TextCompositionLabel.fixTextContentDescription(true))
        assertNull(TextCompositionLabel.fixTextMetaSuffix(false))
        assertNull(TextCompositionLabel.fixTextContentDescription(false))
    }

    @Test
    fun addEmojisMarksAiAddsEmojis() {
        assertEquals(" · AI adds emojis", TextCompositionLabel.addEmojisMetaSuffix(true))
        assertEquals("AI composition adds emojis", TextCompositionLabel.addEmojisContentDescription(true))
        assertNull(TextCompositionLabel.addEmojisMetaSuffix(false))
        assertNull(TextCompositionLabel.addEmojisContentDescription(false))
    }

    @Test
    fun contentDescriptionSpeaksAiCompose() {
        assertEquals(
            "AI text composition on",
            TextCompositionLabel.contentDescription(true),
        )
    }
}
