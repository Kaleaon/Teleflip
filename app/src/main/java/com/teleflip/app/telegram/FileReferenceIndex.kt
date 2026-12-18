package com.teleflip.app.telegram

import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MessageModel

/**
 * Synchronized reverse file-ID index for chats and resident messages.
 *
 * Allows [FileUpdateFlow] to resolve candidate chat IDs in O(1) instead of
 * linearly scanning `pendingChats`, `chatMap`, and all resident `_messages`
 * on every TDLib file update. Message buckets are rebuilt from resident
 * messages on chat eviction, chat close trimming, memory trim, and when
 * [compactionThreshold] is exceeded; out-of-band stale entries are still
 * lazily pruned on lookup.
 */
class FileReferenceIndex(
    private val compactionThreshold: Int = DEFAULT_MESSAGE_FILE_COMPACTION_THRESHOLD,
) {
    companion object {
        const val DEFAULT_MESSAGE_FILE_COMPACTION_THRESHOLD: Int = 2048
    }

    private val avatarFileIdToChatIds = HashMap<Int, MutableSet<Long>>()
    private val chatIdToAvatarFileId = HashMap<Long, Int>()
    private val messageFileIdToChatIds = HashMap<Int, MutableSet<Long>>()
    private var nextCompactionThreshold: Int = compactionThreshold.coerceAtLeast(1)

    @Synchronized
    fun indexChatAvatar(
        chatId: Long,
        avatarFileId: Int,
    ) {
        val previousFileId = chatIdToAvatarFileId[chatId]
        if (previousFileId == avatarFileId || (previousFileId == null && avatarFileId <= 0)) {
            return
        }
        if (previousFileId != null) {
            removeAvatarEntryLocked(previousFileId, chatId)
        }
        if (avatarFileId > 0) {
            chatIdToAvatarFileId[chatId] = avatarFileId
            avatarFileIdToChatIds.getOrPut(avatarFileId) { LinkedHashSet() }.add(chatId)
        } else {
            chatIdToAvatarFileId.remove(chatId)
        }
    }

    @Synchronized
    fun indexChats(chats: Collection<ChatModel>) {
        for (chat in chats) {
            indexChatAvatar(chat.id, chat.avatarFileId)
        }
    }

    @Synchronized
    fun replaceChats(chats: Collection<ChatModel>) {
        avatarFileIdToChatIds.clear()
        chatIdToAvatarFileId.clear()
        for (chat in chats) {
            if (chat.avatarFileId > 0) {
                chatIdToAvatarFileId[chat.id] = chat.avatarFileId
                avatarFileIdToChatIds.getOrPut(chat.avatarFileId) { LinkedHashSet() }.add(chat.id)
            }
        }
    }

    @Synchronized
    fun chatIdsForAvatar(fileId: Int): Set<Long> {
        if (fileId <= 0) return emptySet()
        return avatarFileIdToChatIds[fileId]?.toSet() ?: emptySet()
    }

    @Synchronized
    fun pruneChatAvatar(
        fileId: Int,
        chatId: Long,
    ) {
        removeAvatarEntryLocked(fileId, chatId)
        if (chatIdToAvatarFileId[chatId] == fileId) {
            chatIdToAvatarFileId.remove(chatId)
        }
    }

    @Synchronized
    fun indexMessageFileIds(
        chatId: Long,
        mediaFileId: Int,
        linkPreviewPhotoFileId: Int = 0,
        paidMediaFileIds: Collection<Int> = emptyList(),
    ) {
        if (mediaFileId > 0) {
            messageFileIdToChatIds.getOrPut(mediaFileId) { LinkedHashSet() }.add(chatId)
        }
        if (linkPreviewPhotoFileId > 0) {
            messageFileIdToChatIds.getOrPut(linkPreviewPhotoFileId) { LinkedHashSet() }.add(chatId)
        }
        for (fileId in paidMediaFileIds) {
            if (fileId > 0) {
                messageFileIdToChatIds.getOrPut(fileId) { LinkedHashSet() }.add(chatId)
            }
        }
    }

    @Synchronized
    fun indexMessage(
        chatId: Long,
        message: MessageModel,
    ) {
        indexMessageFileIds(
            chatId = chatId,
            mediaFileId = message.mediaFileId,
            linkPreviewPhotoFileId = message.linkPreview?.photoFileId ?: 0,
            paidMediaFileIds =
                if (message.paidMediaItems.isEmpty()) {
                    emptyList()
                } else {
                    message.paidMediaItems.map { it.fileId }
                },
        )
    }

    @Synchronized
    fun indexMessages(
        chatId: Long,
        messages: Collection<MessageModel>,
    ) {
        for (message in messages) {
            indexMessage(chatId, message)
        }
    }

    @Synchronized
    fun indexAllMessages(messagesByChat: Map<Long, List<MessageModel>>) {
        for ((chatId, list) in messagesByChat) {
            indexMessages(chatId, list)
        }
    }

    @Synchronized
    fun replaceMessages(messagesByChat: Map<Long, List<MessageModel>>) {
        messageFileIdToChatIds.clear()
        indexAllMessages(messagesByChat)
        updateNextCompactionThresholdLocked()
    }

    @Synchronized
    fun compactIfNeeded(messagesByChat: Map<Long, List<MessageModel>>): Boolean {
        if (messageFileIdToChatIds.size <= nextCompactionThreshold) {
            return false
        }
        replaceMessages(messagesByChat)
        return true
    }

    @Synchronized
    fun messageFileEntryCount(): Int = messageFileIdToChatIds.size

    @Synchronized
    fun chatIdsForMessageFile(fileId: Int): Set<Long> {
        if (fileId <= 0) return emptySet()
        return messageFileIdToChatIds[fileId]?.toSet() ?: emptySet()
    }

    @Synchronized
    fun pruneMessageChat(
        fileId: Int,
        chatId: Long,
    ) {
        val bucket = messageFileIdToChatIds[fileId] ?: return
        bucket.remove(chatId)
        if (bucket.isEmpty()) {
            messageFileIdToChatIds.remove(fileId)
        }
    }

    @Synchronized
    fun clear() {
        avatarFileIdToChatIds.clear()
        chatIdToAvatarFileId.clear()
        messageFileIdToChatIds.clear()
        nextCompactionThreshold = compactionThreshold.coerceAtLeast(1)
    }

    private fun updateNextCompactionThresholdLocked() {
        val base = compactionThreshold.coerceAtLeast(1)
        val currentSize = messageFileIdToChatIds.size
        nextCompactionThreshold =
            if (currentSize >= base) {
                val headroom = (Int.MAX_VALUE - currentSize).coerceAtMost(base)
                currentSize + headroom
            } else {
                base
            }
    }

    private fun removeAvatarEntryLocked(
        fileId: Int,
        chatId: Long,
    ) {
        val bucket = avatarFileIdToChatIds[fileId] ?: return
        bucket.remove(chatId)
        if (bucket.isEmpty()) {
            avatarFileIdToChatIds.remove(fileId)
        }
    }
}
