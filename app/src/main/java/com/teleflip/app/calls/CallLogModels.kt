// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.calls

/**
 * Outcome of a historical one-to-one Telegram call message.
 */
enum class CallOutcome {
    COMPLETED,
    MISSED,
    DECLINED,
    DISCONNECTED,
    CANCELLED,
}

/**
 * Typed representation of a `TdApi.MessageCall` entry returned by
 * `TdApi.SearchCallMessages`.
 */
data class CallLogEntry(
    val messageId: Long,
    val chatId: Long,
    val userId: Long,
    val peerName: String,
    val avatarLetters: String,
    val avatarFilePath: String?,
    val isOutgoing: Boolean,
    val isVideo: Boolean,
    val outcome: CallOutcome,
    val durationSec: Int,
    val dateSec: Int,
    val timeLabel: String,
)

/**
 * Single cursor-paginated page returned by `TdApi.SearchCallMessages`.
 */
data class CallLogPage(
    val entries: List<CallLogEntry>,
    val nextOffset: String,
    val totalCount: Int,
)

/**
 * Pure pagination helpers for merging older `SearchCallMessages` pages
 * without duplicating rows or disturbing existing order.
 */
object CallLogPagination {
    fun mergePage(
        existing: List<CallLogEntry>,
        incoming: List<CallLogEntry>,
    ): List<CallLogEntry> {
        if (existing.isEmpty()) return incoming.distinctBy { it.messageId }
        if (incoming.isEmpty()) return existing
        val seenIds = HashSet<Long>(existing.size + incoming.size)
        val merged = ArrayList<CallLogEntry>(existing.size + incoming.size)
        for (entry in existing) {
            if (seenIds.add(entry.messageId)) {
                merged.add(entry)
            }
        }
        for (entry in incoming) {
            if (seenIds.add(entry.messageId)) {
                merged.add(entry)
            }
        }
        return merged
    }
}
