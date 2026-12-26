// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import org.drinkless.tdlib.TdApi

/** One rendered message row inside [ChatPreviewDialog]. */
data class ChatPreviewItem(
    val messageId: Long,
    val senderName: String,
    val body: String,
    val timestamp: String,
)

/**
 * Pure formatting and pagination policy for the read-only chat preview modal.
 * Kept dependency-free so all rules are covered by plain JUnit tests.
 */
object ChatPreviewPolicy {
    /** Hard cap per TDLib history batch to stay safe on 48 MiB flip-phone heaps. */
    const val BATCH_LIMIT: Int = 25

    /** Maximum number of older batches that can be loaded from the preview modal. */
    const val MAX_OLDER_BATCHES: Int = 1

    fun headerTitle(chatTitle: String): String = "Preview: $chatTitle"

    fun statusSubtitle(
        unreadCount: Int,
        isMarkedUnread: Boolean,
    ): String =
        when {
            unreadCount > 0 -> "Read-only · $unreadCount unread preserved"
            isMarkedUnread -> "Read-only · Unread mark preserved"
            else -> "Read-only · Unread state preserved"
        }

    fun leftSoftkeyLabel(
        unreadCount: Int,
        isMarkedUnread: Boolean,
    ): String = if (unreadCount > 0 || isMarkedUnread) "Mark Read" else "Mark Unread"

    fun canLoadOlderBatch(
        olderBatchesLoaded: Int,
        isLoading: Boolean,
        hasMoreHistory: Boolean,
        oldestMessageId: Long,
    ): Boolean = olderBatchesLoaded < MAX_OLDER_BATCHES && !isLoading && hasMoreHistory && oldestMessageId != 0L

    /**
     * Prepends an older chronological batch above [existing] while deduplicating
     * by [ChatPreviewItem.messageId]. Returns the merged list and count of newly
     * prepended items so the caller can preserve scroll/focus position.
     */
    fun prependOlderBatch(
        existing: List<ChatPreviewItem>,
        olderChronological: List<ChatPreviewItem>,
    ): Pair<List<ChatPreviewItem>, Int> {
        if (olderChronological.isEmpty()) return existing to 0
        val seenIds = existing.mapTo(HashSet(existing.size)) { it.messageId }
        val uniqueOlder = olderChronological.filter { seenIds.add(it.messageId) }
        if (uniqueOlder.isEmpty()) return existing to 0
        return (uniqueOlder + existing) to uniqueOlder.size
    }

    /**
     * Summarizes a [TdApi.MessageContent] into compact text or a media type
     * label (e.g. `Photo · caption`, `Voice note`, `File · report.pdf`) so
     * media-only chats and forum groups render cleanly without crashing.
     */
    fun formatContentSummary(content: TdApi.MessageContent?): String {
        if (content == null) return "Message"
        return formatMediaContent(content)
            ?: formatMetaContent(content)
            ?: formatForumContent(content)
            ?: "Unsupported message"
    }
}

private fun formatMediaContent(content: TdApi.MessageContent): String? =
    when (content) {
        is TdApi.MessageText -> content.text?.text?.trim().orEmpty().ifEmpty { "Message" }
        is TdApi.MessagePhoto -> labelWithCaption("Photo", content.caption?.text)
        is TdApi.MessageVideo -> labelWithCaption("Video", content.caption?.text)
        is TdApi.MessageVoiceNote -> formatVoiceNote(content)
        is TdApi.MessageDocument -> formatDocument(content)
        is TdApi.MessageAudio -> formatAudio(content)
        is TdApi.MessageAnimation -> labelWithCaption("GIF", content.caption?.text)
        is TdApi.MessageVideoNote -> "Video note"
        is TdApi.MessageSticker -> formatSticker(content)
        else -> null
    }

private fun formatMetaContent(content: TdApi.MessageContent): String? =
    when (content) {
        is TdApi.MessagePoll -> formatPoll(content)
        is TdApi.MessageLocation -> "Location"
        is TdApi.MessageVenue -> formatVenue(content)
        is TdApi.MessageContact -> formatContact(content)
        is TdApi.MessageCall -> if (content.isVideo) "Video call" else "Voice call"
        is TdApi.MessagePinMessage -> "Pinned a message"
        else -> null
    }

private fun formatForumContent(content: TdApi.MessageContent): String? =
    when (content) {
        is TdApi.MessageForumTopicCreated -> "Topic created: ${content.name}".trim()
        is TdApi.MessageForumTopicEdited -> "Topic edited"
        is TdApi.MessageForumTopicIsClosedToggled -> if (content.isClosed) "Topic closed" else "Topic reopened"
        else -> null
    }

private fun formatVenue(content: TdApi.MessageVenue): String {
    val title = content.venue?.title?.trim().orEmpty()
    return if (title.isNotEmpty()) "Location · $title" else "Location"
}

private fun labelWithCaption(
    label: String,
    caption: String?,
): String {
    val clean = caption?.trim().orEmpty()
    return if (clean.isNotEmpty()) "$label · $clean" else label
}

private fun formatVoiceNote(content: TdApi.MessageVoiceNote): String {
    val duration = content.voiceNote?.duration ?: 0
    val durLabel = formatDuration(duration)
    val base = if (durLabel.isNotEmpty()) "Voice note · $durLabel" else "Voice note"
    return labelWithCaption(base, content.caption?.text)
}

private fun formatDocument(content: TdApi.MessageDocument): String {
    val fileName = content.document?.fileName?.trim().orEmpty()
    val base = if (fileName.isNotEmpty()) "File · $fileName" else "File"
    return labelWithCaption(base, content.caption?.text)
}

private fun formatAudio(content: TdApi.MessageAudio): String {
    val title = content.audio?.title?.trim().orEmpty()
    val base = if (title.isNotEmpty()) "Audio · $title" else "Audio"
    return labelWithCaption(base, content.caption?.text)
}

private fun formatSticker(content: TdApi.MessageSticker): String {
    val emoji = content.sticker?.emoji?.trim().orEmpty()
    return if (emoji.isNotEmpty()) "Sticker $emoji" else "Sticker"
}

private fun formatPoll(content: TdApi.MessagePoll): String {
    val question = content.poll?.question?.text?.trim().orEmpty()
    return if (question.isNotEmpty()) "Poll · $question" else "Poll"
}

private fun formatContact(content: TdApi.MessageContact): String {
    val c = content.contact
    val name = listOfNotNull(c?.firstName, c?.lastName).joinToString(" ").trim()
    return if (name.isNotEmpty()) "Contact · $name" else "Contact"
}

private fun formatDuration(seconds: Int): String {
    if (seconds <= 0) return ""
    val mins = seconds / 60
    val secs = seconds % 60
    return "$mins:${secs.toString().padStart(2, '0')}"
}
