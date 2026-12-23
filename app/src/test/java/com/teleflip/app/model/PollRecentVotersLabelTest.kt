package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PollRecentVotersLabelTest {
    @Test
    fun knownCountShowsLabelAndSuffix() {
        assertEquals("1 recent voter", PollRecentVotersLabel.recentVotersLabel(1))
        assertEquals(" · 1 recent voter", PollRecentVotersLabel.lineSuffix(1))
        assertEquals("3 recent voters", PollRecentVotersLabel.recentVotersLabel(3))
        assertEquals(" · 3 recent voters", PollRecentVotersLabel.lineSuffix(3))
    }

    @Test
    fun unknownCountRendersNothing() {
        assertNull(PollRecentVotersLabel.recentVotersLabel(0))
        assertEquals("", PollRecentVotersLabel.lineSuffix(0))
        assertNull(PollRecentVotersLabel.recentVotersLabel(-2))
        assertEquals("", PollRecentVotersLabel.lineSuffix(-2))
    }

    @Test
    fun pollOptionDefaultsToNoRecentVoters() {
        val option = PollOption(text = "Red")
        assertEquals(0, option.recentVoterCount)
        assertEquals(" · 2 recent voters", PollRecentVotersLabel.lineSuffix(option.copy(recentVoterCount = 2).recentVoterCount))
    }
}
