package com.teleflip.app.ui

import android.text.Editable
import android.text.Spannable
import android.text.style.BackgroundColorSpan
import org.drinkless.tdlib.TdApi

data class TrackedCustomEmoji(
    val customEmojiId: Long,
    val offset: Int,
    val length: Int,
    val expectedText: String,
)

data class CustomEmojiInsertion(
    val newText: String,
    val newCursor: Int,
    val replaceStart: Int,
    val replaceEnd: Int,
    val insertedText: String,
)

/**
 * Subtle highlight span for inline custom emoji fallback glyphs inside `et_compose_input`.
 */
class CustomEmojiHighlightSpan(color: Int) : BackgroundColorSpan(color)

/**
 * Tracks inline custom emoji fallback glyphs inserted into the composer draft and emits
 * `TdApi.TextEntityTypeCustomEmoji` entities when the message is sent.
 */
class CustomEmojiDraftTracker {
    private val trackedEmojis = mutableListOf<TrackedCustomEmoji>()

    fun trackedSpans(): List<TrackedCustomEmoji> = trackedEmojis.toList()

    fun snapshot(): List<TrackedCustomEmoji> = trackedEmojis.toList()

    fun restore(spans: List<TrackedCustomEmoji>) {
        trackedEmojis.clear()
        trackedEmojis.addAll(spans.sortedBy { it.offset })
    }

    fun insertCustomEmoji(
        currentText: String,
        cursor: Int,
        fallbackEmoji: String,
        customEmojiId: Long,
    ): CustomEmojiInsertion {
        val clampedCursor = cursor.coerceIn(0, currentText.length)
        val glyph = fallbackEmoji.ifBlank { DEFAULT_CUSTOM_EMOJI_GLYPH }
        val newText =
            buildString {
                append(currentText, 0, clampedCursor)
                append(glyph)
                append(currentText, clampedCursor, currentText.length)
            }
        onTextChanged(
            start = clampedCursor,
            deletedCount = 0,
            insertedCount = glyph.length,
            currentText = newText,
        )
        if (customEmojiId != 0L) {
            trackedEmojis.add(
                TrackedCustomEmoji(
                    customEmojiId = customEmojiId,
                    offset = clampedCursor,
                    length = glyph.length,
                    expectedText = glyph,
                ),
            )
            trackedEmojis.sortBy { it.offset }
        }
        return CustomEmojiInsertion(
            newText = newText,
            newCursor = clampedCursor + glyph.length,
            replaceStart = clampedCursor,
            replaceEnd = clampedCursor,
            insertedText = glyph,
        )
    }

    fun onTextChanged(
        start: Int,
        deletedCount: Int,
        insertedCount: Int,
        currentText: CharSequence? = null,
    ) {
        if (trackedEmojis.isEmpty()) return
        val editEnd = start + deletedCount
        val delta = insertedCount - deletedCount
        val updated = mutableListOf<TrackedCustomEmoji>()
        for (span in trackedEmojis) {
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
        trackedEmojis.clear()
        trackedEmojis.addAll(updated)
    }

    fun buildEntitiesForTrimmedText(rawText: String): List<TdApi.TextEntity> {
        if (trackedEmojis.isEmpty() || rawText.isBlank()) return emptyList()
        val leadingTrim = rawText.indexOfFirst { !it.isWhitespace() }
        if (leadingTrim < 0) return emptyList()
        val trimmedText = rawText.trim()
        return trackedEmojis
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
                        TdApi.TextEntityTypeCustomEmoji(span.customEmojiId),
                    )
                } else {
                    null
                }
            }
    }

    fun applyHighlights(
        editable: Editable?,
        highlightColor: Int = DEFAULT_HIGHLIGHT_COLOR,
    ) {
        if (editable == null) return
        val existing = editable.getSpans(0, editable.length, CustomEmojiHighlightSpan::class.java)
        existing.forEach { editable.removeSpan(it) }
        for (span in trackedEmojis) {
            val end = span.offset + span.length
            if (span.offset >= 0 && end <= editable.length &&
                editable.subSequence(span.offset, end).toString() == span.expectedText
            ) {
                editable.setSpan(
                    CustomEmojiHighlightSpan(highlightColor),
                    span.offset,
                    end,
                    Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
            }
        }
    }

    fun clear() {
        trackedEmojis.clear()
    }

    private fun matchesCurrentText(
        span: TrackedCustomEmoji,
        currentText: CharSequence?,
    ): Boolean {
        if (span.offset < 0 || span.length <= 0) return false
        if (currentText == null) return true
        val end = span.offset + span.length
        if (end > currentText.length) return false
        return currentText.subSequence(span.offset, end).toString() == span.expectedText
    }

    companion object {
        const val DEFAULT_CUSTOM_EMOJI_GLYPH = "✨"
        const val DEFAULT_HIGHLIGHT_COLOR = 0x33FEB300
    }
}
