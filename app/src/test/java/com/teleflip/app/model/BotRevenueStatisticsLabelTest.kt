package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class BotRevenueStatisticsLabelTest {
    @Test
    fun botWithRevenueStatisticsShowsSuffixAndSpokenForm() {
        assertEquals(" · bot revenue statistics available", BotRevenueStatisticsLabel.metaSuffix(true).resolveForTest())
        assertEquals("bot revenue statistics available", BotRevenueStatisticsLabel.contentDescription(true).resolveForTest())
    }

    @Test
    fun unknownOrNoAccessRendersNothing() {
        assertNull(BotRevenueStatisticsLabel.metaSuffix(false).resolveForTest())
        assertNull(BotRevenueStatisticsLabel.contentDescription(false).resolveForTest())
    }
}
