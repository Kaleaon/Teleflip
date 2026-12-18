// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

/**
 * Pure formatting, ordering, and Telegram Premium gating rules for
 * Saved Messages topics and tags. No Android or TDLib classes so it
 * stays plain-JUnit testable.
 */
object SavedMessagesPolicy {
    const val ALL_SAVED_TOPIC_ID = 0L
    const val MAX_TAG_LABEL_LENGTH = 12

    fun sortTopics(topics: List<SavedMessagesTopicModel>): List<SavedMessagesTopicModel> =
        topics.sortedWith(
            compareByDescending<SavedMessagesTopicModel> { it.order }
                .thenByDescending { it.isPinned }
                .thenByDescending { it.topicId },
        )

    fun upsertTopic(
        topics: List<SavedMessagesTopicModel>,
        updated: SavedMessagesTopicModel,
    ): List<SavedMessagesTopicModel> {
        val without = topics.filterNot { it.topicId == updated.topicId }
        return if (updated.order == 0L) {
            sortTopics(without)
        } else {
            sortTopics(without + updated)
        }
    }

    fun hubTopicTitle(topic: SavedMessagesTopicModel): String =
        when {
            topic.isPinned -> "📌 ${topic.title}"
            else -> topic.title
        }

    fun hubTopicSubtitle(topic: SavedMessagesTopicModel): String {
        val preview = topic.lastMessagePreview.trim()
        val time = topic.lastMessageTime.trim()
        return when {
            preview.isNotBlank() && time.isNotBlank() -> "$preview · $time"
            preview.isNotBlank() -> preview
            time.isNotBlank() -> time
            else -> ""
        }
    }

    fun tagPreviewSummary(
        tags: List<SavedMessagesTagModel>,
        maxTags: Int = 3,
    ): String =
        if (tags.isEmpty()) {
            "Browse by emoji tag"
        } else {
            tags.take(maxTags).joinToString(" · ") { formatTagChip(it) }
        }

    fun tagRowLabel(
        tag: SavedMessagesTagModel,
        isSelected: Boolean = false,
    ): String {
        val prefix = if (isSelected) "✓ " else ""
        return "$prefix${formatTagChip(tag)}"
    }

    fun conversationSubtitle(filter: SavedMessagesFilter): String {
        val tagDisplay = formatActiveTag(filter)
        val queryDisplay = filter.query.trim()
        return when {
            filter.isTopicActive && tagDisplay.isNotBlank() -> "${filter.topicTitle} · $tagDisplay"
            filter.isTopicActive && queryDisplay.isNotBlank() -> "${filter.topicTitle} · \"$queryDisplay\""
            filter.isTopicActive -> filter.topicTitle
            tagDisplay.isNotBlank() && queryDisplay.isNotBlank() -> "Tag: $tagDisplay · \"$queryDisplay\""
            tagDisplay.isNotBlank() -> "Tag: $tagDisplay"
            queryDisplay.isNotBlank() -> "Search: \"$queryDisplay\""
            else -> "All Saved Messages"
        }
    }

    fun filterBannerText(filter: SavedMessagesFilter): String? {
        if (!filter.isTagOrQueryActive) return null
        val tagDisplay = formatActiveTag(filter)
        val queryDisplay = filter.query.trim()
        val detail =
            when {
                tagDisplay.isNotBlank() && queryDisplay.isNotBlank() -> "$tagDisplay · \"$queryDisplay\""
                tagDisplay.isNotBlank() -> tagDisplay
                else -> "\"$queryDisplay\""
            }
        return "🏷 Filter: $detail · OK: Switch"
    }

    fun isPremiumRequiredError(errorMessage: String?): Boolean {
        val msg = errorMessage?.lowercase().orEmpty()
        return msg.contains("premium_account_required") ||
            msg.contains("telegram premium") ||
            msg.contains("premium required") ||
            msg.contains("premium is required")
    }

    fun premiumRequiredMessage(): String = "Telegram Premium is required for Saved Messages tags. View as Chats topics remain available."
}

private fun formatTagChip(tag: SavedMessagesTagModel): String {
    val symbol = tag.emoji.ifBlank { tag.reactionKey }
    val label = tag.label.trim()
    val countPart = if (tag.count > 0) " (${tag.count})" else ""
    return if (label.isNotBlank()) {
        "$symbol $label$countPart"
    } else {
        "$symbol$countPart"
    }
}

private fun formatActiveTag(filter: SavedMessagesFilter): String {
    val key = filter.tagKey?.trim().orEmpty()
    if (key.isEmpty()) return ""
    val symbol = filter.tagEmoji.ifBlank { key }
    val label = filter.tagLabel.trim()
    return if (label.isNotBlank()) "$symbol $label" else symbol
}
