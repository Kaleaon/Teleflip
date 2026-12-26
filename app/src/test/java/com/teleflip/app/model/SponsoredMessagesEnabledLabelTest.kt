package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SponsoredMessagesEnabledLabelTest {
    @Test
    fun presentShowsSuffixAndSpokenHint() {
        assertEquals(
            " · sponsored messages on",
            SponsoredMessagesEnabledLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "sponsored messages enabled",
            SponsoredMessagesEnabledLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun noneOrUnknownRendersNothing() {
        assertNull(SponsoredMessagesEnabledLabel.metaSuffix(false).resolveForTest())
        assertNull(SponsoredMessagesEnabledLabel.contentDescription(false).resolveForTest())
    }
}
