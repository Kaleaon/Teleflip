package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CustomStorySoundLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(CustomStorySoundLabel.metaSuffix(false).resolveForTest())
        assertNull(CustomStorySoundLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun customRendersSuffixAndSpokenForm() {
        assertEquals(
            " · custom story sound",
            CustomStorySoundLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "custom story sound",
            CustomStorySoundLabel.contentDescription(true).resolveForTest(),
        )
    }
}
