package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SponsoredMessagesEnabledLabelTest {
    @Test
    fun presentShowsSuffixAndSpokenHint() {
        assertEquals(
            " · sponsored messages on",
            SponsoredMessagesEnabledLabel.metaSuffix(true),
        )
        assertEquals(
            "sponsored messages enabled",
            SponsoredMessagesEnabledLabel.contentDescription(true),
        )
    }

    @Test
    fun noneOrUnknownRendersNothing() {
        assertNull(SponsoredMessagesEnabledLabel.metaSuffix(false))
        assertNull(SponsoredMessagesEnabledLabel.contentDescription(false))
    }
}
