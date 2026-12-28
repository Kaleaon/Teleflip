package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PollRevotingLabelTest {
    @Test
    fun finalVotePollRendersNothing() {
        assertNull(PollRevotingLabel.badgeSuffix(false, false).resolveForTest())
        assertNull(PollRevotingLabel.contentDescription(false, false).resolveForTest())
    }

    @Test
    fun revotablePollIsNamed() {
        assertEquals(
            " · Can change vote",
            PollRevotingLabel.badgeSuffix(true, false).resolveForTest(),
        )
        assertEquals(
            "vote can be changed",
            PollRevotingLabel.contentDescription(true, false).resolveForTest(),
        )
    }

    @Test
    fun closedPollRendersNothing() {
        assertNull(PollRevotingLabel.badgeSuffix(true, true).resolveForTest())
        assertNull(PollRevotingLabel.contentDescription(true, true).resolveForTest())
    }
}
