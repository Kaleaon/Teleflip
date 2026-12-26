package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RevenueAvailableLabelTest {
    @Test
    fun availableShowsSuffixAndSpokenHint() {
        assertEquals(
            " \u00b7 revenue available",
            RevenueAvailableLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "revenue is available to withdraw for this chat",
            RevenueAvailableLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun noneOrUnknownRendersNothing() {
        assertNull(RevenueAvailableLabel.metaSuffix(false).resolveForTest())
        assertNull(RevenueAvailableLabel.contentDescription(false).resolveForTest())
    }
}
