package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StatisticsAccessLabelTest {
    @Test
    fun canViewShowsSuffixAndSpokenHint() {
        assertEquals(
            " · can view statistics",
            StatisticsAccessLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "you can view statistics",
            StatisticsAccessLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun noAccessOrUnknownRendersNothing() {
        assertNull(StatisticsAccessLabel.metaSuffix(false).resolveForTest())
        assertNull(StatisticsAccessLabel.contentDescription(false).resolveForTest())
    }
}
