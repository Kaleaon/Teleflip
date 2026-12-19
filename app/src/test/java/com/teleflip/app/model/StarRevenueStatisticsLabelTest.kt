package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StarRevenueStatisticsLabelTest {
    @Test
    fun canViewShowsSuffixAndSpokenHint() {
        assertEquals(
            " · can view Star revenue statistics",
            StarRevenueStatisticsLabel.metaSuffix(true),
        )
        assertEquals(
            "you can view Star revenue statistics",
            StarRevenueStatisticsLabel.contentDescription(true),
        )
    }

    @Test
    fun noAccessOrUnknownRendersNothing() {
        assertNull(StarRevenueStatisticsLabel.metaSuffix(false))
        assertNull(StarRevenueStatisticsLabel.contentDescription(false))
    }
}
