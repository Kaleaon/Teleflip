// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import com.teleflip.app.model.ChatModel

private const val FNV_OFFSET_BASIS: Long = -0x340d631b7bdddcdbL
private const val FNV_PRIME: Long = 0x100000001b3L

/**
 * Lightweight snapshot fingerprint for `ChatCacheFlow.snapshotChats`
 * change detection, modeled on
 * `LiveMessageRetentionPolicy.MessageSnapshotFingerprint`.
 *
 * Holds no [ChatModel] references so evicted or replaced chat lists
 * become GC-eligible immediately on 48 MiB heap devices. The digest
 * hashes only the fields persisted in [CachedChat], so live-only
 * mutations (typing indicators, online member counts, detail-screen
 * flags) never trigger redundant `chats.jsonl` rewrites.
 */
data class ChatListSnapshotFingerprint(
    val count: Int,
    val firstId: Long,
    val lastId: Long,
    val contentDigest: Long,
) {
    companion object {
        fun of(chats: List<ChatModel>): ChatListSnapshotFingerprint {
            if (chats.isEmpty()) {
                return ChatListSnapshotFingerprint(
                    count = 0,
                    firstId = 0L,
                    lastId = 0L,
                    contentDigest = 0L,
                )
            }
            var digest = FNV_OFFSET_BASIS
            for (chat in chats) {
                digest = mixChat(digest, chat)
            }
            return ChatListSnapshotFingerprint(
                count = chats.size,
                firstId = chats.first().id,
                lastId = chats.last().id,
                contentDigest = digest,
            )
        }
    }
}

private fun mixChat(
    seed: Long,
    chat: ChatModel,
): Long {
    var h = mixCoreFields(seed, chat)
    h = mixMetadataFields(h, chat)
    h = mixLong(h, packBooleanFlags(chat))
    return h
}

private fun mixCoreFields(
    seed: Long,
    chat: ChatModel,
): Long {
    var h = mixLong(seed, chat.id)
    h = mixString(h, chat.title)
    h = mixString(h, chat.lastMessage)
    h = mixString(h, chat.time)
    h = mixInt(h, chat.unreadCount)
    h = mixInt(h, chat.chatType.ordinal)
    h = mixString(h, chat.avatarLetters)
    h = mixInt(h, chat.avatarFileId)
    h = mixString(h, chat.draftText)
    h = mixLongList(h, chat.pinnedMessageIds)
    h = mixString(h, chat.folderName)
    h = mixLong(h, chat.order)
    h = mixLong(h, chat.lastMessageDate)
    h = mixLong(h, chat.lastMessageId)
    h = mixNullableBlankString(h, chat.avatarPath)
    h = mixInt(h, chat.folderPositions.size)
    h = mixInt(h, chat.folderPositions.hashCode())
    return h
}

private fun mixMetadataFields(
    seed: Long,
    chat: ChatModel,
): Long {
    var h = mixInt(seed, chat.unreadMentionCount)
    h = mixInt(h, chat.unreadReactionCount)
    h = mixInt(h, chat.unreadPollVoteCount)
    h = mixInt(h, chat.blockListState)
    h = mixInt(h, chat.videoChatState)
    h = mixInt(h, chat.pendingJoinRequestCount)
    h = mixInt(h, chat.actionBarState)
    h = mixInt(h, chat.availableReactionsState)
    h = mixInt(h, chat.verificationWarningState)
    h = mixInt(h, chat.restrictionState)
    h = mixLong(h, chat.paidMessageStarCount)
    h = mixLong(h, chat.messageSenderUserId)
    h = mixLong(h, chat.messageSenderChatId)
    h = mixString(h, chat.messageSenderName)
    return h
}

private fun packBooleanFlags(chat: ChatModel): Long {
    var bits = 0L
    bits = packBit(bits, 0, chat.isPinned)
    bits = packBit(bits, 1, chat.isMuted)
    bits = packBit(bits, 2, chat.isArchived)
    bits = packBit(bits, 3, chat.isMarkedUnread)
    bits = packBit(bits, 4, chat.hasScheduledMessages)
    bits = packBit(bits, 5, chat.hasProtectedContent)
    bits = packBit(bits, 6, chat.viewAsTopics)
    bits = packBit(bits, 7, chat.isTranslatable)
    bits = packBit(bits, 8, chat.hasWelcomeMessages)
    bits = packBit(bits, 9, chat.defaultDisableNotification)
    bits = packBit(bits, 10, chat.hasEmojiStatus)
    bits = packBit(bits, 11, chat.hasReplyKeyboard)
    bits = packBit(bits, 12, chat.hasGiftColors)
    bits = packBit(bits, 13, chat.hasEmojiBackground)
    bits = packBit(bits, 14, chat.hasBusinessBotManageBar)
    bits = packBit(bits, 15, chat.hasTextComposition)
    bits = packBit(bits, 16, chat.hasMessageSenderChoice)
    bits = packBit(bits, 17, chat.isReadOnlyGroup)
    bits = packBit(bits, 18, chat.isTextOnlyGroup)
    bits = packBit(bits, 19, chat.isReactionsOffGroup)
    bits = packBit(bits, 20, chat.isLinkPreviewsOffGroup)
    bits = packBit(bits, 21, chat.isPinningOffGroup)
    bits = packBit(bits, 22, chat.isInvitesOffGroup)
    bits = packBit(bits, 23, chat.isOtherMessagesOffGroup)
    bits = packBit(bits, 24, chat.isPollsOffGroup)
    bits = packBit(bits, 25, chat.isInfoLockedGroup)
    bits = packBit(bits, 26, chat.isTopicsLockedGroup)
    bits = packBit(bits, 27, chat.hasAutomaticTranslation)
    bits = packBit(bits, 28, chat.hasLinkedChat)
    bits = packBit(bits, 29, chat.joinByRequest)
    bits = packBit(bits, 30, chat.joinToSendMessages)
    bits = packBit(bits, 31, chat.hasLocation)
    bits = packBit(bits, 32, chat.isDirectMessagesGroup)
    bits = packBit(bits, 33, chat.isBroadcastGroup)
    bits = packBit(bits, 34, chat.hasDirectMessagesGroup)
    bits = packBit(bits, 35, chat.hasForumTabs)
    bits = packBit(bits, 36, chat.isAdministeredDirectMessagesGroup)
    bits = packBit(bits, 37, chat.signMessages)
    bits = packBit(bits, 38, chat.showMessageSender)
    bits = packBit(bits, 39, chat.hasForumSidebar)
    return bits
}

private fun mixLong(
    hash: Long,
    value: Long,
): Long = (hash xor value) * FNV_PRIME

private fun mixInt(
    hash: Long,
    value: Int,
): Long = (hash xor value.toLong()) * FNV_PRIME

private fun mixString(
    hash: Long,
    value: String,
): Long {
    val withLen = mixInt(hash, value.length)
    return mixInt(withLen, value.hashCode())
}

private fun mixNullableBlankString(
    hash: Long,
    value: String?,
): Long =
    if (value.isNullOrBlank()) {
        mixInt(hash, 0)
    } else {
        mixString(hash, value)
    }

private fun mixLongList(
    hash: Long,
    values: List<Long>,
): Long {
    var h = mixInt(hash, values.size)
    for (item in values) {
        h = mixLong(h, item)
    }
    return h
}

private fun packBit(
    bits: Long,
    position: Int,
    flag: Boolean,
): Long = if (flag) bits or (1L shl position) else bits
