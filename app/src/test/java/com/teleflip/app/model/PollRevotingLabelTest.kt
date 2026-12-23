package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PollRevotingLabelTest {
    @Test
    fun finalVotePollRendersNothing() {
        assertNull(PollRevotingLabel.badgeSuffix(false, false))
        assertNull(PollRevotingLabel.contentDescription(false, false))
    }

    @Test
    fun revotablePollIsNamed() {
        assertEquals(
            " · Can change vote",
            PollRevotingLabel.badgeSuffix(true, false),
        )
        assertEquals(
            "vote can be changed",
            PollRevotingLabel.contentDescription(true, false),
        )
    }

    @Test
    fun closedPollRendersNothing() {
        assertNull(PollRevotingLabel.badgeSuffix(true, true))
        assertNull(PollRevotingLabel.contentDescription(true, true))
    }
}
