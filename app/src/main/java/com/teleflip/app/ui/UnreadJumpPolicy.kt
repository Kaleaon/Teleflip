// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import com.teleflip.app.model.ChatModel

/**
 * Pure policy for the `#` (KEYCODE_POUND) next-unread jump shortcut on the chat list.
 * Searches forward from the currently focused row and wraps cleanly to the top.
 */
object UnreadJumpPolicy {
    fun isUnread(chat: ChatModel): Boolean = chat.unreadCount > 0 || chat.isMarkedUnread

    /**
     * Returns the index of the next unread chat after [currentIndex] in [chats],
     * wrapping around to index 0 when reaching the end of the list.
     * Pass [currentIndex] < 0 when no chat row is currently focused (for example,
     * when focus is on the tab bar) to jump to the first unread chat.
     * Returns `null` when [chats] contains no unread chats.
     */
    fun findNextUnreadIndex(
        chats: List<ChatModel>,
        currentIndex: Int,
    ): Int? {
        if (chats.isEmpty()) return null
        val start = if (currentIndex in chats.indices) currentIndex + 1 else 0
        for (i in start until chats.size) {
            if (isUnread(chats[i])) return i
        }
        val wrapEnd = if (currentIndex in chats.indices) currentIndex else -1
        for (i in 0..wrapEnd) {
            if (isUnread(chats[i])) return i
        }
        return null
    }

    fun buildMarkAllReadSpec(
        tabName: String,
        unreadCount: Int,
    ): DeletionPromptSpec {
        val cleanTab = tabName.trim().ifBlank { "All" }
        val chatWord = if (unreadCount == 1) "chat" else "chats"
        return DeletionPromptSpec(
            title = "Mark All Read?",
            message =
                "Mark $unreadCount unread $chatWord in \"$cleanTab\" as read? " +
                    "This clears unread counts and manual unread marks.",
            confirmLabel = "Mark All Read",
            cancelLabel = "Cancel",
            scopes =
                listOf(
                    DeletionScopeOption(
                        label = "Mark all read in $cleanTab",
                        description = "Marks $unreadCount unread $chatWord in $cleanTab as read.",
                        revoke = false,
                    ),
                ),
            defaultScopeIndex = 0,
        )
    }
}
