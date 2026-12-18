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

    /**
     * Most ids one ViewMessages call carries. The newest ids are the
     * ones kept, so the read position still advances to the latest
     * message; older ids below them are already covered by it.
     */
    const val MAX_IDS_PER_MARK: Int = 200

    /**
     * Number of leading messages in a list of size [totalCount] that
     * the user has actually reached via the viewport ([lastVisiblePosition])
     * or D-pad focus ([focusedPosition]). Returns 0 when nothing is
     * visible or focused yet so messages below the viewport are never
     * marked read eagerly.
     */
    fun visibleReadCount(
        totalCount: Int,
        lastVisiblePosition: Int,
        focusedPosition: Int,
    ): Int {
        if (totalCount <= 0) return 0
        val maxReached = maxOf(lastVisiblePosition, focusedPosition)
        return if (maxReached < 0) 0 else (maxReached + 1).coerceAtMost(totalCount)
    }

    /**
     * Bounded, watermarked id selection for one mark-read call
     * (Dec 9 2026 OOM on Joe's Schok, 48 MiB heap: the collector
     * rebuilt a LongArray of EVERY inbound id in the open chat on
     * every messages emission — a 95,504-byte allocation, ~12k ids,
     * failed with 8 bytes free). Only inbound ids above
     * [alreadyMarkedUpTo] are fresh, and at most [MAX_IDS_PER_MARK]
     * of the newest fresh ids are returned, so the result is at
     * most 1.6 KB however long the loaded history is. Two passes
     * over the accessors; nothing is allocated but the result.
     * Callers advance their watermark to the returned maximum.
     */
    fun idsToMarkRead(
        count: Int,
        idAt: (Int) -> Long,
        isOutboundAt: (Int) -> Boolean,
        alreadyMarkedUpTo: Long,
    ): LongArray {
        var fresh = 0
        for (i in 0 until count) {
            if (!isOutboundAt(i) && idAt(i) > alreadyMarkedUpTo) fresh++
        }
        if (fresh == 0) return LongArray(0)
        val skip = if (fresh > MAX_IDS_PER_MARK) fresh - MAX_IDS_PER_MARK else 0
        val result = LongArray(fresh - skip)
        var seen = 0
        var out = 0
        for (i in 0 until count) {
            if (isOutboundAt(i) || idAt(i) <= alreadyMarkedUpTo) continue
            if (seen++ < skip) continue
            result[out++] = idAt(i)
        }
        return result
    }
}
