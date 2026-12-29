// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import com.teleflip.app.model.ChatModel

/** Configuration for [ChatPickerDialog]. */
data class ChatPickerConfig(
    val title: String,
    val chats: List<ChatModel>,
    val confirmLabel: String = "Next",
    val subtitle: String? = null,
    val excludeChatId: Long? = null,
    val excludeSecretChats: Boolean = false,
    val onChatsChosen: (List<ChatModel>) -> Unit,
    val onCancel: (() -> Unit)? = null,
)

/** Filter parameters for [ChatPickerPolicy.filterAndOrderChats]. */
data class ChatPickerFilterSpec(
    val query: String = "",
    val category: ForwardTargetCategory = ForwardTargetCategory.ALL,
    val excludeChatId: Long? = null,
    val excludeSecretChats: Boolean = false,
    val isSavedMessagesChatId: (Long) -> Boolean = { false },
)

/**
 * Pure filtering, ordering, and formatting rules for [ChatPickerDialog]
 * and multi-recipient forward/share summary reporting.
 */
object ChatPickerPolicy {
    fun isSavedMessages(
        chat: ChatModel,
        isSavedMessagesChatId: (Long) -> Boolean,
    ): Boolean = chat.isSavedMessages || isSavedMessagesChatId(chat.id)

    fun isEligibleTarget(
        chat: ChatModel,
        excludeChatId: Long?,
        excludeSecretChats: Boolean,
    ): Boolean =
        (excludeChatId == null || chat.id != excludeChatId) &&
            (!excludeSecretChats || !chat.isSecretChat)

    fun filterAndOrderChats(
        localChats: List<ChatModel>,
        remoteChats: List<ChatModel>,
        spec: ChatPickerFilterSpec,
    ): List<ChatModel> {
        val mergedById = LinkedHashMap<Long, ChatModel>(localChats.size + remoteChats.size)
        for (chat in localChats) {
            if (isEligibleTarget(chat, spec.excludeChatId, spec.excludeSecretChats)) {
                mergedById.putIfAbsent(chat.id, chat)
            }
        }
        for (chat in remoteChats) {
            if (isEligibleTarget(chat, spec.excludeChatId, spec.excludeSecretChats)) {
                mergedById.putIfAbsent(chat.id, chat)
            }
        }
        val lowerQuery = spec.query.trim().lowercase()
        val filtered =
            mergedById.values.filter { chat ->
                val isSaved = isSavedMessages(chat, spec.isSavedMessagesChatId)
                spec.category.matches(chat.chatType) && matchesQuery(chat, isSaved, lowerQuery)
            }
        val saved = filtered.filter { isSavedMessages(it, spec.isSavedMessagesChatId) }
        val others = filtered.filterNot { isSavedMessages(it, spec.isSavedMessagesChatId) }
        return saved + others
    }

    private fun matchesQuery(
        chat: ChatModel,
        isSaved: Boolean,
        lowerQuery: String,
    ): Boolean =
        if (lowerQuery.isEmpty()) {
            true
        } else {
            chat.title.lowercase().contains(lowerQuery) ||
                (isSaved && SAVED_MESSAGES_SEARCH_KEY.contains(lowerQuery))
        }

    fun rowSubtitle(
        chat: ChatModel,
        isSaved: Boolean,
    ): String =
        if (isSaved) {
            "Pinned"
        } else {
            ForwardTargetCategory.typeLabel(chat.chatType, chat.isSecretChat)
        }

    fun rowContentDescription(
        chat: ChatModel,
        isSaved: Boolean,
        isSelected: Boolean,
    ): String {
        val state = if (isSelected) "Selected" else "Not selected"
        val base = ForwardTargetCategory.rowLabel(chat.title, chat.chatType, chat.isSecretChat)
        return if (isSaved) "$state, $base, Pinned" else "$state, $base"
    }

    fun formatSelectionCount(count: Int): String = "$count selected"

    fun formatConfirmLabel(
        confirmLabel: String,
        count: Int,
    ): String = if (count > 0) "$confirmLabel ($count)" else confirmLabel

    fun formatForwardSummary(
        messageCount: Int,
        targetChats: List<ChatModel>,
        succeeded: Int,
        failed: Int,
        commentFailed: Int = 0,
    ): Pair<String, Boolean> {
        val (baseLabel, baseIsError) =
            when {
                targetChats.size == 1 && failed == 0 -> {
                    val targetTitle = targetChats.first().title
                    val label =
                        if (messageCount == 1) {
                            "Forwarded to $targetTitle"
                        } else {
                            "Forwarded $messageCount messages to $targetTitle"
                        }
                    label to false
                }
                targetChats.size == 1 -> {
                    val label = if (messageCount == 1) "Failed to forward message" else "Failed to forward messages"
                    label to true
                }
                failed == 0 -> {
                    val label =
                        if (messageCount == 1) {
                            "Forwarded to $succeeded chats"
                        } else {
                            "Forwarded $messageCount messages to $succeeded chats"
                        }
                    label to false
                }
                succeeded == 0 -> "Failed to forward to $failed chats" to true
                else -> "Forwarded to $succeeded chats, $failed failed" to true
            }
        return appendForwardCommentFailureNote(baseLabel, baseIsError, targetChats.size, failed, commentFailed)
    }

    fun formatShareSummary(
        succeededChats: List<ChatModel>,
        failed: Int,
    ): Pair<String, Boolean> =
        when {
            succeededChats.size == 1 && failed == 0 -> "Sent to ${succeededChats.first().title}" to false
            succeededChats.isNotEmpty() && failed == 0 -> "Sent to ${succeededChats.size} chats" to false
            succeededChats.isNotEmpty() -> "Sent to ${succeededChats.size} chats, $failed failed" to true
            failed == 1 -> "Failed to send shared item" to true
            else -> "Failed to send to $failed chats" to true
        }

    private const val SAVED_MESSAGES_SEARCH_KEY = "saved messages"
}

internal fun appendForwardCommentFailureNote(
    baseLabel: String,
    baseIsError: Boolean,
    targetCount: Int,
    forwardFailed: Int,
    commentFailed: Int,
): Pair<String, Boolean> {
    if (commentFailed <= 0) return baseLabel to baseIsError
    val suffix =
        when {
            targetCount == 1 && forwardFailed == 0 -> " (comment failed)"
            targetCount == 1 -> " (comment also failed)"
            commentFailed == 1 -> "; 1 comment failed"
            else -> "; $commentFailed comments failed"
        }
    return "$baseLabel$suffix" to true
}
