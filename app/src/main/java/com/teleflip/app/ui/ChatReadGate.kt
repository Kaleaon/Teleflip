// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

/**
 * Pure read-receipt gate (Joe-reported 1.0.7 bug (d): phantom read
 * receipts — the app marked messages as read when Joe did not have
 * Telegram open anywhere, and someone asked if he was ignoring them).
 *
 * The defect was in MainActivity: the conversation messages collector
 * fired `markMessagesAsRead` on every `_messages` emission while
 * `currentScreen == CONVERSATION`. The collector lives in
 * `lifecycleScope`, so it kept running after `onStop` (End key, flip
 * closed, screen off) — `currentScreen` still said CONVERSATION and
 * `activeChat` was still set — and every incoming message was marked
 * read with `ViewMessages(forceRead = true)` while Joe was not looking
 * at Telegram at all. TDLib's `force_read` means "mark as read even if
 * the chat is closed", so nothing in that path ever asked whether the
 * chat was actually on screen.
 *
 * The rule this pins: a message is marked read only while the
 * conversation screen is current AND the activity is resumed (in the
 * foreground, interactive). Kept dependency-free so it is covered by
 * plain JUnit. MainActivity enforces it in the collector, re-marks on
 * `onResume` (messages that arrived while backgrounded produce no
 * fresh collector emission), and closes the TDLib chat in `onStop` so
 * the open-chat state does not linger while backgrounded.
 */
object ChatReadGate {
    fun shouldMarkAsRead(
        isConversationScreen: Boolean,
        isActivityResumed: Boolean,
    ): Boolean = isConversationScreen && isActivityResumed
}
