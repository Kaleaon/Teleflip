package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class PollMembersOnlyLabelTest {
    @Test
    fun ordinaryPollRendersNothing() {
        assertNull(PollMembersOnlyLabel.badgeSuffix(false).resolveForTest())
        assertNull(PollMembersOnlyLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun membersOnlyPollIsNamed() {
        assertEquals(
            " \u00b7 Members only",
            PollMembersOnlyLabel.badgeSuffix(true).resolveForTest(),
        )
        assertEquals(
            "members-only poll",
            PollMembersOnlyLabel.contentDescription(true).resolveForTest(),
        )
    }
}
