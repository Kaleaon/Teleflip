// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

/**
 * Throttle for outgoing "typing" chat actions (perf round 2,
 * Dec 12 2026). The compose watcher fired SendChatAction on
 * EVERY text change; on a TT9/keypad phone one character is
 * several key presses, each one a TDLib request plus a network
 * round trip competing with the sync traffic the user is
 * waiting on. Telegram shows the typing indicator for about
 * five seconds per action, so re-sending inside that window
 * buys nothing — one action per [MIN_INTERVAL_MS] per chat
 * keeps the indicator lit at a fraction of the cost.
 */
object TypingActionPolicy {
    const val MIN_INTERVAL_MS = 4_000L

    fun shouldSend(
        lastSentAtMs: Long?,
        nowMs: Long,
    ): Boolean = lastSentAtMs == null || nowMs - lastSentAtMs >= MIN_INTERVAL_MS
}
