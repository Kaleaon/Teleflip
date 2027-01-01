// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

/**
 * Immutable snapshot of an active chat-scoped search session kept on the
 * conversation screen for single-key match stepping (`4`/`6`/`9`) and
 * reopening [com.teleflip.app.ui.SearchDialog] without losing query, filters,
 * or loaded results.
 */
@Suppress("LongParameterList")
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
    val maxResults: Int = MAX_RESULTS,
) {
    val remainingCapacity: Int
        get() = (maxResults - results.size).coerceAtLeast(0)

    val hasMorePages: Boolean
        get() = nextFromMessageId != 0L && results.size < maxResults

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

    fun normalized(): InChatSearchSession {
        val effectiveLimit = maxResults.coerceAtLeast(0)
        val cappedResults = if (results.size > effectiveLimit) results.take(effectiveLimit) else results
        val cappedIndex = if (cappedResults.isEmpty()) 0 else currentIndex.coerceIn(0, cappedResults.lastIndex)
        val cappedNextCursor = if (cappedResults.size >= effectiveLimit) 0L else nextFromMessageId
        val cappedTotal = maxOf(totalCount, cappedResults.size)
        val isUnchanged =
            results.size <= effectiveLimit &&
                cappedIndex == currentIndex &&
                cappedNextCursor == nextFromMessageId
        if (isUnchanged && cappedTotal == totalCount) return this
        return copy(
            results = cappedResults,
            currentIndex = cappedIndex,
            nextFromMessageId = cappedNextCursor,
            totalCount = cappedTotal,
        )
    }

    fun appendPage(
        newItems: List<MessageSearchResult>,
        newNextFromMessageId: Long,
        newTotalCount: Int = totalCount,
    ): InChatSearchSession {
        val availableSlots = remainingCapacity
        if (availableSlots == 0) {
            val resolvedTotal = maxOf(newTotalCount, totalCount, results.size)
            return if (nextFromMessageId == 0L && resolvedTotal == totalCount) {
                this
            } else {
                copy(nextFromMessageId = 0L, totalCount = resolvedTotal)
            }
        }
        val expectedSize = results.size + minOf(newItems.size, availableSlots)
        val seenIds = HashSet<Long>(expectedSize)
        for (item in results) {
            seenIds.add(item.messageId)
        }
        val merged = ArrayList<MessageSearchResult>(expectedSize)
        merged.addAll(results)
        var added = 0
        for (item in newItems) {
            if (added >= availableSlots) break
            if (seenIds.add(item.messageId)) {
                merged.add(item)
                added++
            }
        }
        val finalResults = if (added == 0) results else merged
        val resolvedNextCursor =
            if (added == 0 || finalResults.size >= maxResults || newNextFromMessageId == nextFromMessageId) {
                0L
            } else {
                newNextFromMessageId
            }
        return copy(
            results = finalResults,
            nextFromMessageId = resolvedNextCursor,
            totalCount = maxOf(newTotalCount, finalResults.size),
        )
    }

    companion object {
        const val MAX_RESULTS = 50
    }
}
