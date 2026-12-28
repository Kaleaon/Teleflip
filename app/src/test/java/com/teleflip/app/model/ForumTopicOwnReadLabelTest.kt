// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ForumTopicOwnReadLabelTest {
    @Test
    fun ownLastMessageReachedByOutboxIsRead() {
        assertTrue(ForumTopicOwnReadLabel.isOwnLastMessageRead(100L, true, 100L))
        assertTrue(ForumTopicOwnReadLabel.isOwnLastMessageRead(100L, true, 101L))
        assertEquals(
            "(your last message was read)",
            ForumTopicOwnReadLabel.label(true).resolveForTest(),
        )
    }

    @Test
    fun unreadOrUnknownRendersNothing() {
        assertFalse(ForumTopicOwnReadLabel.isOwnLastMessageRead(100L, true, 99L))
        assertFalse(ForumTopicOwnReadLabel.isOwnLastMessageRead(100L, true, 0L))
        assertFalse(ForumTopicOwnReadLabel.isOwnLastMessageRead(0L, true, 100L))
        assertNull(ForumTopicOwnReadLabel.label(false).resolveForTest())
    }

    @Test
    fun someoneElsesLastMessageIsNeverOwnRead() {
        assertFalse(ForumTopicOwnReadLabel.isOwnLastMessageRead(100L, false, 100L))
        assertFalse(ForumTopicOwnReadLabel.isOwnLastMessageRead(100L, false, 200L))
    }
}
