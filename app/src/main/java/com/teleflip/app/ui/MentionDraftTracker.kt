package com.teleflip.app.ui

import com.teleflip.app.model.GroupMember
import org.drinkless.tdlib.TdApi

data class MentionTrigger(
    val startIndex: Int,
    val endIndex: Int,
    val query: String,
)

data class TrackedMention(
    val userId: Long,
    val offset: Int,
    val length: Int,
    val expectedText: String,
)

data class MentionInsertion(
    val newText: String,
    val newCursor: Int,
    val replaceStart: Int,
    val replaceEnd: Int,
    val insertedText: String,
)

/**
 * Tracks `@` mention triggers, cancel suppression, and `TextEntityTypeMentionName`
 * spans for group members who do not have a public `@username`.
 */
class MentionDraftTracker {
    private val trackedMentions = mutableListOf<TrackedMention>()
    private var suppressedAtIndex: Int = -1

    fun trackedSpans(): List<TrackedMention> = trackedMentions.toList()

    fun findMentionTrigger(
        text: CharSequence,
        cursor: Int,
    ): MentionTrigger? {
        if (cursor <= 0 || cursor > text.length) return null
        var idx = cursor - 1
        while (idx >= 0 && !text[idx].isWhitespace() && text[idx] != '@') {
            idx--
        }
        if (idx < 0 || text[idx] != '@') return null
        if (idx > 0 && !text[idx - 1].isWhitespace()) return null
        if (idx == suppressedAtIndex) return null
        val query = text.subSequence(idx + 1, cursor).toString()
        return MentionTrigger(startIndex = idx, endIndex = cursor, query = query)
    }

    fun suppressTriggerAt(atIndex: Int) {
        suppressedAtIndex = atIndex
    }

    fun insertMention(
        currentText: String,
        cursor: Int,
        member: GroupMember,
        replaceTrigger: MentionTrigger? = null,
    ): MentionInsertion {
        val clampedCursor = cursor.coerceIn(0, currentText.length)
        val replaceStart: Int
        val replaceEnd: Int
        if (replaceTrigger != null &&
            replaceTrigger.startIndex in 0..currentText.length &&
            replaceTrigger.endIndex in replaceTrigger.startIndex..currentText.length
        ) {
            replaceStart = replaceTrigger.startIndex
            replaceEnd = replaceTrigger.endIndex
        } else {
            replaceStart = clampedCursor
            replaceEnd = clampedCursor
        }

        val cleanUsername = member.username.trim().removePrefix("@")
        val insertedText: String
        val newTracked: TrackedMention?
        if (cleanUsername.isNotEmpty()) {
            insertedText = "@$cleanUsername "
            newTracked = null
        } else {
            val displayName = member.name.trim().ifEmpty { "User" }
            insertedText = "$displayName "
            newTracked =
                TrackedMention(
                    userId = member.userId,
                    offset = replaceStart,
                    length = displayName.length,
                    expectedText = displayName,
                )
        }

        val newText =
            buildString {
                append(currentText, 0, replaceStart)
                append(insertedText)
                append(currentText, replaceEnd, currentText.length)
            }
        onTextChanged(
            start = replaceStart,
            deletedCount = replaceEnd - replaceStart,
            insertedCount = insertedText.length,
            currentText = newText,
        )
        if (newTracked != null) {
            trackedMentions.add(newTracked)
            trackedMentions.sortBy { it.offset }
        }
        suppressedAtIndex = -1
        return MentionInsertion(
            newText = newText,
            newCursor = replaceStart + insertedText.length,
            replaceStart = replaceStart,
            replaceEnd = replaceEnd,
            insertedText = insertedText,
        )
    }

    fun onTextChanged(
        start: Int,
        deletedCount: Int,
        insertedCount: Int,
        currentText: CharSequence? = null,
    ) {
        val editEnd = start + deletedCount
        val delta = insertedCount - deletedCount

        if (suppressedAtIndex != -1) {
            when {
                editEnd <= suppressedAtIndex -> suppressedAtIndex += delta
                start <= suppressedAtIndex -> suppressedAtIndex = -1
            }
        }

        if (trackedMentions.isEmpty()) return
        val updated = mutableListOf<TrackedMention>()
        for (span in trackedMentions) {
            val spanEnd = span.offset + span.length
            val candidate =
                when {
                    start >= spanEnd -> span
                    editEnd <= span.offset -> span.copy(offset = span.offset + delta)
                    else -> null
                }
            if (candidate != null && matchesCurrentText(candidate, currentText)) {
                updated.add(candidate)
            }
        }
        trackedMentions.clear()
        trackedMentions.addAll(updated)
    }

    fun buildEntitiesForTrimmedText(rawText: String): List<TdApi.TextEntity> {
        if (trackedMentions.isEmpty() || rawText.isBlank()) return emptyList()
        val leadingTrim = rawText.indexOfFirst { !it.isWhitespace() }
        if (leadingTrim < 0) return emptyList()
        val trimmedText = rawText.trim()
        return trackedMentions
            .sortedBy { it.offset }
            .mapNotNull { span ->
                val adjustedOffset = span.offset - leadingTrim
                val adjustedEnd = adjustedOffset + span.length
                val valid =
                    adjustedOffset >= 0 &&
                        span.length > 0 &&
                        adjustedEnd <= trimmedText.length &&
                        trimmedText.substring(adjustedOffset, adjustedEnd) == span.expectedText
                if (valid) {
                    TdApi.TextEntity(
                        adjustedOffset,
                        span.length,
                        TdApi.TextEntityTypeMentionName(span.userId),
                    )
                } else {
                    null
                }
            }
    }

    fun clear() {
        trackedMentions.clear()
        suppressedAtIndex = -1
    }

    private fun matchesCurrentText(
        span: TrackedMention,
        currentText: CharSequence?,
    ): Boolean {
        if (span.offset < 0 || span.length <= 0) return false
        if (currentText == null) return true
        val end = span.offset + span.length
        if (end > currentText.length) return false
        return currentText.subSequence(span.offset, end).toString() == span.expectedText
    }
}
