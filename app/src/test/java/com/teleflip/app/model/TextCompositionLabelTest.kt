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
    fun contentDescriptionSpeaksAiCompose() {
        assertEquals(
            "AI text composition on",
            TextCompositionLabel.contentDescription(true),
        )
    }
}
