package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UnreadMentionLabelTest {
    @Test
    fun noMentionRendersNothing() {
        assertNull(UnreadMentionLabel.metaSuffix(false).resolveForTest())
        assertNull(UnreadMentionLabel.contentDescription(false).resolveForTest())
    }

    @Test
    fun unreadMentionRendersInMetaAndSpokenForm() {
        assertEquals(" · @ mention", UnreadMentionLabel.metaSuffix(true).resolveForTest())
        assertEquals(
            "mentions you, unread",
            UnreadMentionLabel.contentDescription(true).resolveForTest(),
        )
    }
}
