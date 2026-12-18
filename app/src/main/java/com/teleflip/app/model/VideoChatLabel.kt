package com.teleflip.app.model

/**
 * Display label for a chat video chat. TDLib carries
 * the state on `TdApi.Chat` (`videoChat.groupCallId`
 * non-zero when a video chat exists,
 * `videoChat.hasParticipants` when people are in it)
 * and keeps it live with `UpdateChatVideoChat`; it
 * was dropped everywhere, so nothing in the list
 * said a video chat is running. The model stores
 * the [NONE]/[EMPTY]/[LIVE] code. Display only.
 */
object VideoChatLabel {
    const val NONE = 0
    const val EMPTY = 1
    const val LIVE = 2

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(state: Int): String? =
        when (state) {
            EMPTY -> " · video chat"
            LIVE -> " · live video chat"
            else -> null
        }

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(state: Int): String? =
        when (state) {
            EMPTY -> "video chat"
            LIVE -> "live video chat"
            else -> null
        }
}
