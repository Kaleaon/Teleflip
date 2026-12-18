package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MessageListAnchorPolicyTest {
    @Test
    fun restoreKeepsCapturedAnchor() {
        val anchor = MessageListAnchorPolicy.Anchor(position = 42, offsetPx = -18)
        assertEquals(anchor, MessageListAnchorPolicy.restoreTarget(anchor, itemCount = 100))
    }

    @Test
    fun restoreClampsPastTheEnd() {
        val anchor = MessageListAnchorPolicy.Anchor(position = 42, offsetPx = 0)
        assertEquals(
            MessageListAnchorPolicy.Anchor(position = 9, offsetPx = 0),
            MessageListAnchorPolicy.restoreTarget(anchor, itemCount = 10),
        )
    }

    @Test
    fun nothingToRestoreWithoutAnchorOrMessages() {
        assertNull(MessageListAnchorPolicy.restoreTarget(null, itemCount = 100))
        assertNull(
            MessageListAnchorPolicy.restoreTarget(
                MessageListAnchorPolicy.Anchor(position = 3, offsetPx = 0),
                itemCount = 0,
            ),
        )
        assertNull(
            MessageListAnchorPolicy.restoreTarget(
                MessageListAnchorPolicy.Anchor(position = -1, offsetPx = 0),
                itemCount = 100,
            ),
        )
    }

    @Test
    fun driftOnlyWhenPositionOrOffsetMoved() {
        val anchor = MessageListAnchorPolicy.Anchor(position = 42, offsetPx = -18)
        assertFalse(MessageListAnchorPolicy.drifted(anchor, 42, -18))
        assertTrue(MessageListAnchorPolicy.drifted(anchor, 7, -18))
        assertTrue(MessageListAnchorPolicy.drifted(anchor, 42, 0))
    }
}
