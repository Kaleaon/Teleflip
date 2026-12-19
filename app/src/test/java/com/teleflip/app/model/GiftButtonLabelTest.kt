package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GiftButtonLabelTest {
    @Test
    fun noneRendersNothing() {
        assertNull(GiftButtonLabel.metaSuffix(false))
        assertNull(GiftButtonLabel.contentDescription(false))
    }

    @Test
    fun setRendersSuffixAndSpokenForm() {
        assertEquals(
            " · gift button",
            GiftButtonLabel.metaSuffix(true),
        )
        assertEquals(
            "gift button",
            GiftButtonLabel.contentDescription(true),
        )
    }
}
