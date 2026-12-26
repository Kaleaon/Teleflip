package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SponsoredMessagesLabelTest {
    @Test
    fun sponsoredShowsSuffixAndSpokenHint() {
        assertEquals(
            " · may show sponsored posts",
            SponsoredMessagesLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "may show sponsored posts",
            SponsoredMessagesLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun notSponsoredOrUnknownRendersNothing() {
        assertNull(SponsoredMessagesLabel.metaSuffix(false).resolveForTest())
        assertNull(SponsoredMessagesLabel.contentDescription(false).resolveForTest())
    }
}
