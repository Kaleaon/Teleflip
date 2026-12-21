package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class RevenueWithdrawalLabelTest {
    @Test
    fun enabledShowsSuffixAndSpokenHint() {
        assertEquals(
            " · revenue withdrawal enabled",
            RevenueWithdrawalLabel.metaSuffix(true),
        )
        assertEquals(
            "revenue withdrawal is enabled for this chat",
            RevenueWithdrawalLabel.contentDescription(true),
        )
    }

    @Test
    fun disabledOrUnknownRendersNothing() {
        assertNull(RevenueWithdrawalLabel.metaSuffix(false))
        assertNull(RevenueWithdrawalLabel.contentDescription(false))
    }
}
