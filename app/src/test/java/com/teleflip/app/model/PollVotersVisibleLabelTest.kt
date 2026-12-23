package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PollVotersVisibleLabelTest {
    @Test
    fun hiddenVoterListRendersNothing() {
        assertNull(PollVotersVisibleLabel.badgeSuffix(false))
        assertNull(PollVotersVisibleLabel.contentDescription(false))
    }

    @Test
    fun visibleVoterListIsNamed() {
        assertEquals(
            " · Voters visible",
            PollVotersVisibleLabel.badgeSuffix(true),
        )
        assertEquals(
            "voter list is visible",
            PollVotersVisibleLabel.contentDescription(true),
        )
    }
}
