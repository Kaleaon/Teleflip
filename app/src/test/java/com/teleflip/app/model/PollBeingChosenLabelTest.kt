package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test

class PollBeingChosenLabelTest {
    @Test
    fun sendingVoteShowsLabelAndSuffix() {
        assertEquals("vote sending", PollBeingChosenLabel.beingChosenLabel(true).resolveForTest())
        assertEquals(" · vote sending", PollBeingChosenLabel.lineSuffix(true).resolveForTest())
    }

    @Test
    fun notSendingRendersNothing() {
        assertNull(PollBeingChosenLabel.beingChosenLabel(false).resolveForTest())
        assertEquals("", PollBeingChosenLabel.lineSuffix(false).resolveForTest())
    }

    @Test
    fun pollOptionDefaultsToNotSending() {
        val option = PollOption(text = "Red")
        assertFalse(option.isBeingChosen)
        assertEquals(" · vote sending", PollBeingChosenLabel.lineSuffix(option.copy(isBeingChosen = true).isBeingChosen).resolveForTest())
    }
}
