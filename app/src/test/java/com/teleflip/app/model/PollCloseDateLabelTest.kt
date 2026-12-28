package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.util.TimeZone

class PollCloseDateLabelTest {
    private val utc: TimeZone = TimeZone.getTimeZone("UTC")

    @Test
    fun noScheduledCloseRendersNothing() {
        assertNull(PollCloseDateLabel.badgeSuffix(0, false, utc).resolveForTest())
        assertNull(PollCloseDateLabel.contentDescription(0, false, utc).resolveForTest())
        assertNull(PollCloseDateLabel.badgeSuffix(-1, false, utc).resolveForTest())
    }

    @Test
    fun closedPollRendersNothing() {
        assertNull(PollCloseDateLabel.badgeSuffix(CLOSE_DATE, true, utc).resolveForTest())
        assertNull(
            PollCloseDateLabel.contentDescription(CLOSE_DATE, true, utc).resolveForTest(),
        )
    }

    @Test
    fun scheduledCloseIsNamed() {
        assertEquals(
            " · Closes Dec 25, 3:30 PM",
            PollCloseDateLabel.badgeSuffix(CLOSE_DATE, false, utc).resolveForTest(),
        )
        assertEquals(
            "poll closes Dec 25, 3:30 PM",
            PollCloseDateLabel.contentDescription(CLOSE_DATE, false, utc).resolveForTest(),
        )
    }

    private companion object {
        // 2026-12-25 15:30:00 UTC.
        const val CLOSE_DATE = 1798212600
    }
}
