package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RevenueBalanceLabelTest {
    @Test
    fun balanceShowsSuffixAndSpokenHint() {
        assertEquals(
            " · revenue balance",
            RevenueBalanceLabel.metaSuffix(true).resolveForTest(),
        )
        assertEquals(
            "this chat has a revenue balance",
            RevenueBalanceLabel.contentDescription(true).resolveForTest(),
        )
    }

    @Test
    fun noneOrUnknownRendersNothing() {
        assertNull(RevenueBalanceLabel.metaSuffix(false).resolveForTest())
        assertNull(RevenueBalanceLabel.contentDescription(false).resolveForTest())
    }
}
