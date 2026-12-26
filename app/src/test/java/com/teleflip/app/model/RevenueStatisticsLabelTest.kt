package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RevenueStatisticsLabelTest {
    @Test
    fun canViewShowsSuffixAndSpokenHint() {
        assertEquals(
            " · can view revenue statistics",
            RevenueStatisticsLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "you can view revenue statistics",
            RevenueStatisticsLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun noAccessOrUnknownRendersNothing() {
        assertNull(RevenueStatisticsLabel.metaSuffix(false).resolveForTest())
        assertNull(RevenueStatisticsLabel.contentDescription(false).resolveForTest())
    }
}
