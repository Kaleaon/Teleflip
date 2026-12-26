package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UnreadPollVotesLabelTest {
    @Test
    fun noUnreadVotesRendersNothing() {
        assertNull(UnreadPollVotesLabel.metaSuffix(false).resolveForTest())
        assertNull(UnreadPollVotesLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun unreadVotesRenderInMetaAndSpokenForm() {
        assertEquals(" · new poll votes", UnreadPollVotesLabel.metaSuffix(true).resolveForTest())
        assertEquals(
            "new poll votes, unread",
            UnreadPollVotesLabel.contentDescription(true).resolveForTest(),
        )
    }
}
