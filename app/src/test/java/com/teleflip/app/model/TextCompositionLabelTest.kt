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
    fun translateMarksAiTranslatesToLanguage() {
        assertEquals(" \u00b7 AI translates to es", TextCompositionLabel.translateMetaSuffix("es"))
        assertEquals("AI composition translates to pt-br", TextCompositionLabel.translateContentDescription("PT-BR"))
        assertNull(TextCompositionLabel.translateMetaSuffix(""))
        assertNull(TextCompositionLabel.translateContentDescription("not a code!"))
        assertEquals("", TextCompositionLabel.normalizeLanguage(null))
    }

    @Test
    fun styleMarksAiStyleName() {
        assertEquals(" · AI style: formal", TextCompositionLabel.styleMetaSuffix("formal"))
        assertEquals(" · AI style: short", TextCompositionLabel.styleMetaSuffix(" short "))
        assertNull(TextCompositionLabel.styleMetaSuffix(""))
        assertNull(TextCompositionLabel.styleMetaSuffix("bad\nname!"))
        assertEquals("", normalizeAiStyleName(null))
    }

    @Test
    fun contentDescriptionSpeaksAiCompose() {
        assertEquals(
            "AI text composition on",
            TextCompositionLabel.contentDescription(true),
        )
    }
}
