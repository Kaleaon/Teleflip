package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class CommunityAddChatRequestsLabelTest {
    @Test
    fun pendingRequestsShowSuffixAndSpokenHint() {
        assertEquals(
            " · 1 community add-chat request",
            CommunityAddChatRequestsLabel.metaSuffix(1).resolveForTest(),
        )
        assertEquals(
            " · 3 community add-chat requests",
            CommunityAddChatRequestsLabel.metaSuffix(3).resolveForTest(),
        )
        assertEquals(
            "1 pending community add-chat request",
            CommunityAddChatRequestsLabel.contentDescription(1).resolveForTest(),
        )
        assertEquals(
            "3 pending community add-chat requests",
            CommunityAddChatRequestsLabel.contentDescription(3).resolveForTest(),
        )
    }

    @Test
    fun noneOrUnknownRendersNothing() {
        assertNull(CommunityAddChatRequestsLabel.metaSuffix(0).resolveForTest())
        assertNull(CommunityAddChatRequestsLabel.contentDescription(0).resolveForTest())
        assertNull(CommunityAddChatRequestsLabel.metaSuffix(-1).resolveForTest())
        assertNull(CommunityAddChatRequestsLabel.contentDescription(-1).resolveForTest())
    }
}
