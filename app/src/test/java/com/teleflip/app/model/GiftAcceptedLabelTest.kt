package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class GiftAcceptedLabelTest {
    @Test
    fun giftableShowsSuffixAndSpokenHint() {
        assertEquals(
            " · gifts accepted",
            GiftAcceptedLabel.metaSuffix(true),
        )
        assertEquals(
            "gifts accepted",
            GiftAcceptedLabel.contentDescription(true),
        )
    }

    @Test
    fun notGiftableOrUnknownRendersNothing() {
        assertNull(GiftAcceptedLabel.metaSuffix(false))
        assertNull(GiftAcceptedLabel.contentDescription(false))
    }
}
