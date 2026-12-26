package com.teleflip.app.notifications

import com.teleflip.app.model.ChatModel

object NotificationBadgePolicy {
    fun computeBadgeCount(
        chats: Collection<ChatModel>,
        showBadge: Boolean,
        includeMutedChats: Boolean,
        countUnreadMessages: Boolean,
    ): Int {
        if (!showBadge) return 0
        var total = 0
        for (chat in chats) {
            if (!includeMutedChats && chat.isMuted) continue
            if (countUnreadMessages) {
                total +=
                    when {
                        chat.unreadCount > 0 -> chat.unreadCount
                        chat.isMarkedUnread -> 1
                        else -> 0
                    }
            } else if (chat.unreadCount > 0 || chat.isMarkedUnread) {
                total += 1
            }
        }
        return total
    }
}
