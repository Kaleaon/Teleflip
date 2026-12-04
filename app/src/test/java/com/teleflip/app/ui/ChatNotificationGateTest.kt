// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Pure tests for [ChatNotificationGate] (Joe-reported 1.0.7 bug (e):
 * tapping a notification doesn't clear it). The gate is the single
 * rule deciding whether an incoming message posts a notification:
 * only for a chat Joe is not currently looking at.
 */
class ChatNotificationGateTest {
    private fun shouldPost(
        chatId: Long = 101L,
        openChatId: Long = 0L,
        alreadyPresent: Boolean = false,
        isOutgoing: Boolean = false,
        backgroundPushEnabled: Boolean = true,
        isMuted: Boolean = false,
    ): Boolean =
        ChatNotificationGate.shouldPostMessageNotification(
            chatId = chatId,
            openChatId = openChatId,
            alreadyPresent = alreadyPresent,
            isOutgoing = isOutgoing,
            backgroundPushEnabled = backgroundPushEnabled,
            isMuted = isMuted,
        )

    @Test
    fun postsForUnopenedChat() {
        assertTrue(shouldPost(chatId = 101L, openChatId = 0L))
    }

    @Test
    fun suppressesForOpenChat() {
        // The tap-replay case: the chat Joe just opened must not
        // re-post its own notification.
        assertFalse(shouldPost(chatId = 101L, openChatId = 101L))
    }

    @Test
    fun postsForOtherChatWhileOneIsOpen() {
        assertTrue(shouldPost(chatId = 202L, openChatId = 101L))
    }

    @Test
    fun suppressesAlreadyPresentMessage() {
        assertFalse(shouldPost(alreadyPresent = true))
    }

    @Test
    fun suppressesOutgoingMessage() {
        assertFalse(shouldPost(isOutgoing = true))
    }

    @Test
    fun suppressesWhenBackgroundPushDisabled() {
        assertFalse(shouldPost(backgroundPushEnabled = false))
    }

    @Test
    fun suppressesMutedChat() {
        assertFalse(shouldPost(isMuted = true))
    }
}
