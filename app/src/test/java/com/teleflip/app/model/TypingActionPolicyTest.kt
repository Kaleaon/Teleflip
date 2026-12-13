// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class TypingActionPolicyTest {
    @Test
    fun firstKeystrokeSends() {
        assertTrue(TypingActionPolicy.shouldSend(null, 1_000L))
    }

    @Test
    fun keystrokesInsideWindowAreThrottled() {
        assertFalse(TypingActionPolicy.shouldSend(1_000L, 1_001L))
        assertFalse(TypingActionPolicy.shouldSend(1_000L, 4_999L))
    }

    @Test
    fun windowExpirySendsAgain() {
        assertTrue(TypingActionPolicy.shouldSend(1_000L, 5_000L))
        assertTrue(TypingActionPolicy.shouldSend(1_000L, 60_000L))
    }
}
