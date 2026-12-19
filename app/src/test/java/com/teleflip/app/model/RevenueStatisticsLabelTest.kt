package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RevenueStatisticsLabelTest {
    @Test
    fun canViewShowsSuffixAndSpokenHint() {
        assertEquals(
            " · can view revenue statistics",
            RevenueStatisticsLabel.metaSuffix(true),
        )
        assertEquals(
            "you can view revenue statistics",
            RevenueStatisticsLabel.contentDescription(true),
        )
    }

    @Test
    fun noAccessOrUnknownRendersNothing() {
        assertNull(RevenueStatisticsLabel.metaSuffix(false))
        assertNull(RevenueStatisticsLabel.contentDescription(false))
    }
}
