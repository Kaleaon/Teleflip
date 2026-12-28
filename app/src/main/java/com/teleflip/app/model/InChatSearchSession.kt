// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

/**
 * Immutable snapshot of an active chat-scoped search session kept on the
 * conversation screen for single-key match stepping (`4`/`6`/`9`) and
 * reopening [com.teleflip.app.ui.SearchDialog] without losing query, filters,
 * or loaded results.
 */
data class InChatSearchSession(
    val chatId: Long,
    val query: String,
    val attachmentFilter: SearchFilterPolicy.AttachmentFilter = SearchFilterPolicy.AttachmentFilter.ALL,
    val dateBounds: SearchFilterPolicy.DateBounds = SearchFilterPolicy.DateBounds(),
    val senderUserId: Long? = null,
    val senderName: String? = null,
    val results: List<MessageSearchResult> = emptyList(),
    val currentIndex: Int = 0,
    val nextFromMessageId: Long = 0L,
    val totalCount: Int = results.size,
) {
    val hasMorePages: Boolean
        get() = nextFromMessageId != 0L

    val currentMatch: MessageSearchResult?
        get() = results.getOrNull(currentIndex)

    val canStepPrev: Boolean
        get() = currentIndex > 0

    val canStepNext: Boolean
        get() = currentIndex < results.lastIndex || hasMorePages

    fun counterText(): String {
        if (results.isEmpty()) return "0 of 0"
        val ordinal = (currentIndex + 1).coerceIn(1, results.size)
        val suffix = if (hasMorePages) "+" else ""
        return "$ordinal of ${results.size}$suffix"
    }

    fun displayQueryLabel(): String {
        val trimmed = query.trim()
        if (trimmed.isNotEmpty()) return trimmed
        val filterParts =
            buildList {
                if (attachmentFilter != SearchFilterPolicy.AttachmentFilter.ALL) {
                    add(attachmentFilter.chipLabel)
                }
                if (!senderName.isNullOrBlank()) {
                    add(senderName.trim())
                }
                if (dateBounds.isActive) {
                    add(dateBounds.chipLabel)
                }
            }
        return filterParts.joinToString(" · ").ifEmpty { "Search" }
    }

    fun accessibilityAnnouncement(): String {
        if (results.isEmpty()) return "No matches"
        return "Match ${counterText()}"
    }

    fun withIndex(index: Int): InChatSearchSession {
        if (results.isEmpty()) return copy(currentIndex = 0)
        return copy(currentIndex = index.coerceIn(0, results.lastIndex))
    }

    fun appendPage(
        newItems: List<MessageSearchResult>,
        newNextFromMessageId: Long,
        newTotalCount: Int = totalCount,
    ): InChatSearchSession {
        val seenIds = results.mapTo(HashSet(results.size)) { it.messageId }
        val uniqueNew = newItems.filter { seenIds.add(it.messageId) }
        val merged = if (uniqueNew.isEmpty()) results else results + uniqueNew
        val resolvedNextCursor =
            if (uniqueNew.isEmpty() || newNextFromMessageId == nextFromMessageId) {
                0L
            } else {
                newNextFromMessageId
            }
        return copy(
            results = merged,
            nextFromMessageId = resolvedNextCursor,
            totalCount = maxOf(newTotalCount, merged.size),
        )
    }
}
