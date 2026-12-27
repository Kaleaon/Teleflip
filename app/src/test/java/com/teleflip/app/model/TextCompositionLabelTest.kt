package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TextCompositionLabelTest {
    @Test
    fun metaSuffixMarksAiCompose() {
        assertEquals(
            " · AI compose",
            TextCompositionLabel.metaSuffix(true).resolveForTest(),
        )
    }

    @Test
    fun noCompositionRendersNothing() {
        assertNull(TextCompositionLabel.metaSuffix(false).resolveForTest())
        assertNull(TextCompositionLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun fixTextMarksAiFixesText() {
        assertEquals(" · AI fixes text", TextCompositionLabel.fixTextMetaSuffix(true).resolveForTest())
        assertEquals("AI composition fixes text", TextCompositionLabel.fixTextContentDescription(true).resolveForTest())
        assertNull(TextCompositionLabel.fixTextMetaSuffix(false).resolveForTest())
        assertNull(TextCompositionLabel.fixTextContentDescription(false).resolveForTest())
    }

    @Test
    fun addEmojisMarksAiAddsEmojis() {
        assertEquals(" · AI adds emojis", TextCompositionLabel.addEmojisMetaSuffix(true).resolveForTest())
        assertEquals("AI composition adds emojis", TextCompositionLabel.addEmojisContentDescription(true).resolveForTest())
        assertNull(TextCompositionLabel.addEmojisMetaSuffix(false).resolveForTest())
        assertNull(TextCompositionLabel.addEmojisContentDescription(false).resolveForTest())
    }

    @Test
    fun translateMarksAiTranslatesToLanguage() {
        assertEquals(" \u00b7 AI translates to es", TextCompositionLabel.translateMetaSuffix("es").resolveForTest())
        assertEquals("AI composition translates to pt-br", TextCompositionLabel.translateContentDescription("PT-BR").resolveForTest())
        assertNull(TextCompositionLabel.translateMetaSuffix("").resolveForTest())
        assertNull(TextCompositionLabel.translateContentDescription("not a code!").resolveForTest())
        assertEquals("", TextCompositionLabel.normalizeLanguage(null))
    }

    @Test
    fun styleMarksAiStyleName() {
        assertEquals(" · AI style: formal", TextCompositionLabel.styleMetaSuffix("formal").resolveForTest())
        assertEquals(" · AI style: short", TextCompositionLabel.styleMetaSuffix(" short ").resolveForTest())
        assertNull(TextCompositionLabel.styleMetaSuffix("").resolveForTest())
        assertNull(TextCompositionLabel.styleMetaSuffix("bad\nname!").resolveForTest())
        assertEquals("", normalizeAiStyleName(null))
    }

    @Test
    fun contentDescriptionSpeaksAiCompose() {
        assertEquals(
            "AI text composition on",
            TextCompositionLabel.contentDescription(true).resolveForTest(),
        )
    }
}
