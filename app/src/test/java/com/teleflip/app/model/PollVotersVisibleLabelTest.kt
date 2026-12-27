package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PollVotersVisibleLabelTest {
    @Test
    fun hiddenVoterListRendersNothing() {
        assertNull(PollVotersVisibleLabel.badgeSuffix(false).resolveForTest())
        assertNull(PollVotersVisibleLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun visibleVoterListIsNamed() {
        assertEquals(
            " · Voters visible",
            PollVotersVisibleLabel.badgeSuffix(true).resolveForTest(),
        )
        assertEquals(
            "voter list is visible",
            PollVotersVisibleLabel.contentDescription(true).resolveForTest(),
        )
    }
}
