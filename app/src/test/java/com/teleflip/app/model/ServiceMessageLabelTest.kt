// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Service-message labels (parity §3.4): the parameterized wording
 * for service contents that used to render as bare "[Message]".
 * Periods read in the largest exact unit and never rounder than
 * set; missing values claim nothing.
 */
class ServiceMessageLabelTest {
    @Test
    fun autoDeleteOffAndExactPeriods() {
        assertEquals("⏱️ [Auto-delete turned off]", ServiceMessageLabel.autoDeleteLabel(0).resolveForTest())
        assertEquals("⏱️ [Auto-delete turned off]", ServiceMessageLabel.autoDeleteLabel(-5).resolveForTest())
        assertEquals("⏱️ [Auto-delete set to 1 day]", ServiceMessageLabel.autoDeleteLabel(86_400).resolveForTest())
        assertEquals("⏱️ [Auto-delete set to 1 week]", ServiceMessageLabel.autoDeleteLabel(604_800).resolveForTest())
        assertEquals("⏱️ [Auto-delete set to 1 month]", ServiceMessageLabel.autoDeleteLabel(2_592_000).resolveForTest())
        assertEquals("⏱️ [Auto-delete set to 3 months]", ServiceMessageLabel.autoDeleteLabel(7_776_000).resolveForTest())
    }

    @Test
    fun autoDeleteNeverRoundsUp() {
        assertEquals("⏱️ [Auto-delete set to 36 hours]", ServiceMessageLabel.autoDeleteLabel(129_600).resolveForTest())
        assertEquals("⏱️ [Auto-delete set to 90 minutes]", ServiceMessageLabel.autoDeleteLabel(5_400).resolveForTest())
        assertEquals("⏱️ [Auto-delete set to 45 seconds]", ServiceMessageLabel.autoDeleteLabel(45).resolveForTest())
        assertEquals("⏱️ [Auto-delete set to 1 second]", ServiceMessageLabel.autoDeleteLabel(1).resolveForTest())
    }

    @Test
    fun togglesNameBothStates() {
        assertEquals("🧵 [Topic hidden]", ServiceMessageLabel.forumTopicHiddenLabel(true).resolveForTest())
        assertEquals("🧵 [Topic shown]", ServiceMessageLabel.forumTopicHiddenLabel(false).resolveForTest())
        assertEquals(
            "🔒 [Protected content turned on]",
            ServiceMessageLabel.protectedContentLabel(true).resolveForTest(),
        )
        assertEquals(
            "🔓 [Protected content turned off]",
            ServiceMessageLabel.protectedContentLabel(false).resolveForTest(),
        )
    }

    @Test
    fun gameScoreAndVideoChatLength() {
        assertEquals("🎮 [Game score: 0]", ServiceMessageLabel.gameScoreLabel(0).resolveForTest())
        assertEquals("🎮 [Game score: 120]", ServiceMessageLabel.gameScoreLabel(120).resolveForTest())
        assertEquals("🎮 [Game score]", ServiceMessageLabel.gameScoreLabel(-1).resolveForTest())
        assertEquals("📹 [Video chat ended]", ServiceMessageLabel.videoChatEndedLabel(0).resolveForTest())
        assertEquals("📹 [Video chat ended • 45s]", ServiceMessageLabel.videoChatEndedLabel(45).resolveForTest())
        assertEquals("📹 [Video chat ended • 2m 5s]", ServiceMessageLabel.videoChatEndedLabel(125).resolveForTest())
        assertEquals("📹 [Video chat ended • 1h 2m]", ServiceMessageLabel.videoChatEndedLabel(3_720).resolveForTest())
    }
}
