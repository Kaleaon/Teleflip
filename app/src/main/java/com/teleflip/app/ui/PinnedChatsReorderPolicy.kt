// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import com.teleflip.app.model.ChatFolderModel
import com.teleflip.app.model.ChatFolderPolicy
import com.teleflip.app.model.ChatListTarget
import com.teleflip.app.model.ChatModel
import com.teleflip.app.telegram.sortChatsPinnedFirst

/**
 * Pure policy helpers for resolving pinned chats per [ChatListTarget] and
 * deciding when the "Reorder pinned chats" menu option should be shown.
 */
object PinnedChatsReorderPolicy {
    const val MIN_PINNED_TO_REORDER = 2
    const val SPEED_DIAL_SLOT_COUNT = 9

    fun resolvePinnedChats(
        target: ChatListTarget,
        allChats: List<ChatModel>,
        chatFolders: List<ChatFolderModel> = emptyList(),
        folderChatIds: Map<Int, List<Long>> = emptyMap(),
    ): List<ChatModel> =
        when (target) {
            is ChatListTarget.Main ->
                sortChatsPinnedFirst(allChats.filter { !it.isArchived && it.isPinned })
            is ChatListTarget.Archive ->
                sortChatsPinnedFirst(allChats.filter { it.isArchived && it.isPinned })
            is ChatListTarget.Folder ->
                chatFolders.find { it.id == target.folderId }?.let { folder ->
                    ChatFolderPolicy.filterAndSortForFolder(
                        allChats = allChats,
                        folder = folder,
                        serverFolderChatIds = folderChatIds[folder.id].orEmpty(),
                    ).filter { it.isPinned }
                }.orEmpty()
        }

    fun shouldShowReorderOption(
        target: ChatListTarget,
        isAllFoldersAggregateTab: Boolean,
        allChats: List<ChatModel>,
        chatFolders: List<ChatFolderModel> = emptyList(),
        folderChatIds: Map<Int, List<Long>> = emptyMap(),
    ): Boolean {
        if (isAllFoldersAggregateTab) return false
        return resolvePinnedChats(target, allChats, chatFolders, folderChatIds).size >= MIN_PINNED_TO_REORDER
    }

    fun subtitleForTarget(
        target: ChatListTarget,
        chatFolders: List<ChatFolderModel> = emptyList(),
    ): String {
        val listName =
            when (target) {
                is ChatListTarget.Main -> "Main"
                is ChatListTarget.Archive -> "Archive"
                is ChatListTarget.Folder ->
                    chatFolders.find { it.id == target.folderId }?.title?.ifBlank { null } ?: "Folder"
            }
        return "$listName · Keypad 1-9 order"
    }

    fun movedStatusMessage(
        chatTitle: String,
        newIndex: Int,
    ): String {
        val slot = newIndex + 1
        return if (slot <= SPEED_DIAL_SLOT_COUNT) {
            "Moved '$chatTitle' to key $slot"
        } else {
            "Moved '$chatTitle' to position $slot"
        }
    }
}
