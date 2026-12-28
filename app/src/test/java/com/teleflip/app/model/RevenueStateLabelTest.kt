package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RevenueStateLabelTest {
    @Test
    fun maskRoundTripsEachFlag() {
        assertEquals(0, RevenueStateLabel.stateOf(false, false, false, false))
        assertEquals(15, RevenueStateLabel.stateOf(true, true, true, true))
        val state = RevenueStateLabel.stateOf(true, false, true, false)
        assertTrue(RevenueStateLabel.withdrawalEnabledOf(state))
        assertFalse(RevenueStateLabel.hasAvailableOf(state))
        assertTrue(RevenueStateLabel.hasBalanceOf(state))
        assertFalse(RevenueStateLabel.hasTotalOf(state))
    }

    @Test
    fun zeroStateHasNoFlags() {
        assertFalse(RevenueStateLabel.withdrawalEnabledOf(0))
        assertFalse(RevenueStateLabel.hasAvailableOf(0))
        assertFalse(RevenueStateLabel.hasBalanceOf(0))
        assertFalse(RevenueStateLabel.hasTotalOf(0))
    }
}
