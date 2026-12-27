package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CustomSoundLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(CustomSoundLabel.metaSuffix(false).resolveForTest())
        assertNull(CustomSoundLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun customRendersSuffixAndSpokenForm() {
        assertEquals(
            " · custom sound",
            CustomSoundLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "custom sound",
            CustomSoundLabel.contentDescription(true).resolveForTest(),
        )
    }
}
