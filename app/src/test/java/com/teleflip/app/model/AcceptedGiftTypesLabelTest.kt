package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class AcceptedGiftTypesLabelTest {
    @Test
    fun noneRendersNothing() {
        assertEquals(0, AcceptedGiftTypesLabel.maskOf(false, false, false, false, false))
        assertNull(AcceptedGiftTypesLabel.metaSuffix(0).resolveForTest())
        assertNull(AcceptedGiftTypesLabel.contentDescription(0).resolveForTest())
        assertNull(AcceptedGiftTypesLabel.metaSuffix(32).resolveForTest())
    }

    @Test
    fun maskPacksEachTypeAndRendersSuffixAndSpokenForm() {
        assertEquals(21, AcceptedGiftTypesLabel.maskOf(true, false, true, false, true))
        assertEquals(31, AcceptedGiftTypesLabel.maskOf(true, true, true, true, true))
        assertEquals(
            " · accepts gifts: unlimited, upgraded, premium subscription",
            AcceptedGiftTypesLabel.metaSuffix(21).resolveForTest(),
        )
        assertEquals(
            "accepts gifts: unlimited, limited, upgraded, channel, premium subscription",
            AcceptedGiftTypesLabel.contentDescription(31).resolveForTest(),
        )
    }
}
