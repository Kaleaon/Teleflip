package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PartnerSetBackgroundLabelTest {
    @Test
    fun setShowsSuffixAndSpokenHint() {
        assertEquals(
            " · set chat background",
            PartnerSetBackgroundLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "they set the chat background",
            PartnerSetBackgroundLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun notSetOrUnknownRendersNothing() {
        assertNull(PartnerSetBackgroundLabel.metaSuffix(false).resolveForTest())
        assertNull(PartnerSetBackgroundLabel.contentDescription(false).resolveForTest())
    }
}
