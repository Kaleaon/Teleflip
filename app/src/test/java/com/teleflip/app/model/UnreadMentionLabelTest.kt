package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class UnreadMentionLabelTest {
    @Test
    fun noMentionRendersNothing() {
        assertNull(UnreadMentionLabel.metaSuffix(false))
        assertNull(UnreadMentionLabel.contentDescription(false))
    }

    @Test
    fun unreadMentionRendersInMetaAndSpokenForm() {
        assertEquals(" · @ mention", UnreadMentionLabel.metaSuffix(true))
        assertEquals(
            "mentions you, unread",
            UnreadMentionLabel.contentDescription(true),
        )
    }
}
