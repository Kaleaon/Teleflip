package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StatisticsAccessLabelTest {
    @Test
    fun canViewShowsSuffixAndSpokenHint() {
        assertEquals(
            " · can view statistics",
            StatisticsAccessLabel.metaSuffix(true),
        )
        assertEquals(
            "you can view statistics",
            StatisticsAccessLabel.contentDescription(true),
        )
    }

    @Test
    fun noAccessOrUnknownRendersNothing() {
        assertNull(StatisticsAccessLabel.metaSuffix(false))
        assertNull(StatisticsAccessLabel.contentDescription(false))
    }
}
