package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GiftAcceptedLabelTest {
    @Test
    fun giftableShowsSuffixAndSpokenHint() {
        assertEquals(
            " · gifts accepted",
            GiftAcceptedLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "gifts accepted",
            GiftAcceptedLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun notGiftableOrUnknownRendersNothing() {
        assertNull(GiftAcceptedLabel.metaSuffix(false).resolveForTest())
        assertNull(GiftAcceptedLabel.contentDescription(false).resolveForTest())
    }
}
