// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

/**
 * Pure formatting and batch-selection rules for the multi-message picker.
 * Plain-JUnit testable with no Android framework dependencies.
 */
object MessageSelectPolicy {
    private const val MAX_PREVIEW_LENGTH = 70

    fun rowTitle(
        message: MessageModel,
        isSelected: Boolean,
    ): String {
        val check = if (isSelected) "✓" else "○"
        val sender = senderLabel(message)
        val time = message.time.trim()
        val meta =
            when {
                sender.isNotEmpty() && time.isNotEmpty() -> "$sender · $time"
                sender.isNotEmpty() -> sender
                time.isNotEmpty() -> time
                else -> "Message"
            }
        return "$check $meta"
    }

    fun rowSubtitle(message: MessageModel): String {
        val textSnippet = singleLine(message.text)
        val captionSnippet = singleLine(message.mediaCaption)
        val raw =
            when {
                textSnippet.isNotEmpty() -> textSnippet
                captionSnippet.isNotEmpty() && message.mediaType != MediaType.NONE ->
                    "${mediaLabel(message.mediaType)}: $captionSnippet"
                captionSnippet.isNotEmpty() -> captionSnippet
                message.mediaType != MediaType.NONE -> mediaLabel(message.mediaType)
                else -> "Message"
            }
        return if (raw.length <= MAX_PREVIEW_LENGTH) {
            raw
        } else {
            raw.take(MAX_PREVIEW_LENGTH - 1).trimEnd() + "…"
        }
    }

    fun filterForwardable(messages: List<MessageModel>): List<MessageModel> = messages.filterNot { it.isViewOnce || it.isExpiredMedia }

    fun hasAnyCaption(messages: List<MessageModel>): Boolean = messages.any { it.mediaCaption.isNotBlank() }

    fun formatBatchCopyText(messages: List<MessageModel>): String {
        val chronological = messages.sortedBy { it.id }
        val entries =
            chronological.mapNotNull { message ->
                val content = message.text.ifBlank { message.mediaCaption }.trim()
                if (content.isEmpty()) null else senderLabel(message) to content
            }
        if (entries.isEmpty()) return ""
        val includeSender = entries.map { it.first }.distinct().size > 1
        return entries.joinToString("\n") { (sender, content) ->
            if (includeSender && sender.isNotEmpty()) "$sender: $content" else content
        }
    }

    private fun senderLabel(message: MessageModel): String = message.senderName.trim().ifBlank { if (message.isOutbound) "You" else "" }

    private fun mediaLabel(mediaType: MediaType): String =
        when (mediaType) {
            MediaType.PHOTO -> "📷 Photo"
            MediaType.VIDEO -> "🎬 Video"
            MediaType.VOICE -> "🎤 Voice"
            MediaType.AUDIO -> "🎵 Audio"
            MediaType.DOCUMENT -> "📄 Document"
            MediaType.STICKER -> "✨ Sticker"
            MediaType.ANIMATION -> "🎞 GIF"
            MediaType.LOCATION -> "📍 Location"
            MediaType.CONTACT -> "👤 Contact"
            MediaType.POLL -> "📊 Poll"
            else -> "📎 Media"
        }

    private fun singleLine(value: String): String = value.replace(Regex("\\s+"), " ").trim()
}
