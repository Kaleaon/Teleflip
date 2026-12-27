package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PendingPasswordResetLabelTest {
    @Test
    fun pendingResetShowsEffectiveDate() {
        val epoch = 1_700_000_000
        val date =
            java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
                .format(java.util.Date(epoch * 1000L))
        assertEquals(
            "Password reset pending: takes effect $date",
            PendingPasswordResetLabel.headerLine(epoch).resolveForTest(),
        )
    }

    @Test
    fun noPendingResetRendersNothing() {
        assertNull(PendingPasswordResetLabel.headerLine(0).resolveForTest())
        assertNull(PendingPasswordResetLabel.headerLine(-5).resolveForTest())
    }
}
