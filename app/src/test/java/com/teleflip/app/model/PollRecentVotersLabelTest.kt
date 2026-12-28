package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PollRecentVotersLabelTest {
    @Test
    fun knownCountShowsLabelAndSuffix() {
        assertEquals("1 recent voter", PollRecentVotersLabel.recentVotersLabel(1).resolveForTest())
        assertEquals(" · 1 recent voter", PollRecentVotersLabel.lineSuffix(1).resolveForTest())
        assertEquals("3 recent voters", PollRecentVotersLabel.recentVotersLabel(3).resolveForTest())
        assertEquals(" · 3 recent voters", PollRecentVotersLabel.lineSuffix(3).resolveForTest())
    }

    @Test
    fun unknownCountRendersNothing() {
        assertNull(PollRecentVotersLabel.recentVotersLabel(0).resolveForTest())
        assertEquals("", PollRecentVotersLabel.lineSuffix(0).resolveForTest())
        assertNull(PollRecentVotersLabel.recentVotersLabel(-2).resolveForTest())
        assertEquals("", PollRecentVotersLabel.lineSuffix(-2).resolveForTest())
    }

    @Test
    fun pollOptionDefaultsToNoRecentVoters() {
        val option = PollOption(text = "Red")
        assertEquals(0, option.recentVoterCount)
        assertEquals(" · 2 recent voters", PollRecentVotersLabel.lineSuffix(option.copy(recentVoterCount = 2).recentVoterCount).resolveForTest())
    }
}
