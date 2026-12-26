package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GiftColorsLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(GiftColorsLabel.metaSuffix(false).resolveForTest())
        assertNull(GiftColorsLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · gift colors",
            GiftColorsLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "has gift colors",
            GiftColorsLabel.contentDescription(true).resolveForTest(),
        )
    }
}
