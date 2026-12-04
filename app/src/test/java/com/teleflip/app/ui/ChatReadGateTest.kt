// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Plain-JUnit tests for the read-receipt gate (Joe-reported 1.0.7 bug
 * (d)). Pins the rule that a message is marked read only while the
 * conversation screen is current AND the activity is resumed — the
 * backgrounded-conversation case (End key, flip closed, screen off)
 * must never mark read.
 */
class ChatReadGateTest {
    @Test
    fun marksReadOnlyWhenConversationIsResumed() {
        assertTrue(ChatReadGate.shouldMarkAsRead(isConversationScreen = true, isActivityResumed = true))
    }

    @Test
    fun backgroundedConversationDoesNotMarkRead() {
        assertFalse(ChatReadGate.shouldMarkAsRead(isConversationScreen = true, isActivityResumed = false))
    }

    @Test
    fun chatListDoesNotMarkRead() {
        assertFalse(ChatReadGate.shouldMarkAsRead(isConversationScreen = false, isActivityResumed = true))
    }

    @Test
    fun backgroundedChatListDoesNotMarkRead() {
        assertFalse(ChatReadGate.shouldMarkAsRead(isConversationScreen = false, isActivityResumed = false))
    }
}
