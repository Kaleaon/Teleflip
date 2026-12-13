// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import org.drinkless.tdlib.TdApi

/**
 * Pure Kotlin helpers for TDLib [TdApi.ChatAction] labels and multi-peer
 * summaries, following the same stateless convention as [UserPresence.kt]
 * so formatting is consistent across conversation headers and chat list rows.
 */
data class ActivePeerAction(
    val senderKey: String,
    val senderName: String,
    val label: String,
    val messageThreadId: Long = 0L,
    val expiresAtMillis: Long = 0L,
)

private val CHAT_ACTION_LABELS: Map<Int, String> =
    mapOf(
        TdApi.ChatActionTyping.CONSTRUCTOR to "typing…",
        TdApi.ChatActionRecordingVoiceNote.CONSTRUCTOR to "recording voice…",
        TdApi.ChatActionUploadingVoiceNote.CONSTRUCTOR to "sending voice…",
        TdApi.ChatActionRecordingVideoNote.CONSTRUCTOR to "recording video note…",
        TdApi.ChatActionUploadingVideoNote.CONSTRUCTOR to "sending video note…",
        TdApi.ChatActionRecordingVideo.CONSTRUCTOR to "recording video…",
        TdApi.ChatActionUploadingVideo.CONSTRUCTOR to "sending video…",
        TdApi.ChatActionUploadingPhoto.CONSTRUCTOR to "sending photo…",
        TdApi.ChatActionUploadingDocument.CONSTRUCTOR to "sending file…",
        TdApi.ChatActionChoosingSticker.CONSTRUCTOR to "choosing sticker…",
        TdApi.ChatActionChoosingLocation.CONSTRUCTOR to "choosing location…",
        TdApi.ChatActionChoosingContact.CONSTRUCTOR to "choosing contact…",
        TdApi.ChatActionStartPlayingGame.CONSTRUCTOR to "playing game…",
        TdApi.ChatActionWatchingAnimations.CONSTRUCTOR to "watching animation…",
    )

/**
 * Maps a [TdApi.ChatAction] to a concise present-participle label, or `null`
 * for [TdApi.ChatActionCancel] and unknown/null actions.
 */
fun formatChatActionLabel(action: TdApi.ChatAction?): String? {
    if (action == null || action is TdApi.ChatActionCancel) return null
    return CHAT_ACTION_LABELS[action.constructor]
}

/** Stable map key for a TDLib [TdApi.MessageSender], or `null` if unknown. */
fun chatActionSenderKey(sender: TdApi.MessageSender?): String? =
    when (sender) {
        is TdApi.MessageSenderUser -> "u:${sender.userId}"
        is TdApi.MessageSenderChat -> "c:${sender.chatId}"
        else -> null
    }

/** Extracts the forum topic or thread ID from a TDLib [TdApi.MessageTopic], or `0L` if none. */
fun chatActionTopicThreadId(topicId: TdApi.MessageTopic?): Long =
    when (topicId) {
        is TdApi.MessageTopicForum -> topicId.forumTopicId.toLong()
        is TdApi.MessageTopicThread -> topicId.messageThreadId
        else -> 0L
    }

/** Filters active peer actions to those matching [activeTopicId] when a forum topic is open. */
fun filterActionsForTopic(
    actions: Collection<ActivePeerAction>,
    activeTopicId: Long,
): List<ActivePeerAction> =
    if (activeTopicId == 0L) {
        actions.toList()
    } else {
        actions.filter { it.messageThreadId == activeTopicId }
    }

/**
 * Formats one or more active peer actions into a concise status string.
 * Direct chats show the action label directly ("typing…"); groups include
 * sender names for one or two peers and summarize larger groups.
 */
fun formatActiveChatActions(
    actions: Collection<ActivePeerAction>,
    isGroup: Boolean,
): String {
    if (actions.isEmpty()) return ""
    val list = actions.toList()
    val first = list.last()
    if (!isGroup) return first.label

    val distinctLabels = list.map { it.label }.distinct()
    val sharedLabel = if (distinctLabels.size == 1) distinctLabels.first() else null
    val names = list.map { it.senderName.trim() }.filter { it.isNotEmpty() }.distinct()

    return when {
        list.size == 1 -> {
            val name = names.firstOrNull()
            if (name != null) "$name is ${first.label}" else first.label
        }
        list.size == 2 && sharedLabel != null && names.size == 2 ->
            "${names[0]}, ${names[1]} are $sharedLabel"
        sharedLabel != null ->
            "${list.size} people are $sharedLabel"
        else ->
            "${list.size} people are active…"
    }
}
