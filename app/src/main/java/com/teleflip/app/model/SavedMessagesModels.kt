// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

enum class SavedMessagesTopicKind {
    MY_NOTES,
    AUTHOR_HIDDEN,
    SAVED_FROM_CHAT,
}

data class SavedMessagesTopicModel(
    val topicId: Long,
    val kind: SavedMessagesTopicKind,
    val sourceChatId: Long = 0L,
    val title: String,
    val isPinned: Boolean = false,
    val order: Long = 0L,
    val lastMessagePreview: String = "",
    val lastMessageTime: String = "",
)

data class SavedMessagesTagModel(
    val reactionKey: String,
    val emoji: String,
    val label: String = "",
    val count: Int = 0,
)

data class SavedMessagesFilter(
    val topicId: Long = 0L,
    val topicTitle: String = "",
    val tagKey: String? = null,
    val tagEmoji: String = "",
    val tagLabel: String = "",
    val query: String = "",
) {
    val isTopicActive: Boolean
        get() = topicId != 0L

    val isTagOrQueryActive: Boolean
        get() = !tagKey.isNullOrBlank() || query.isNotBlank()

    val isActive: Boolean
        get() = isTopicActive || isTagOrQueryActive
}
