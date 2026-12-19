package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GiftCountLabelTest {
    @Test
    fun profileGiftsShowSuffixAndSpokenHint() {
        assertEquals(
            " · 1 profile gift",
            GiftCountLabel.metaSuffix(1),
        )
        assertEquals(
            "4 profile gifts",
            GiftCountLabel.contentDescription(4),
        )
    }

    @Test
    fun noProfileGiftsRendersNothing() {
        assertNull(GiftCountLabel.metaSuffix(0))
        assertNull(GiftCountLabel.contentDescription(0))
        assertNull(GiftCountLabel.metaSuffix(-1))
    }
}
