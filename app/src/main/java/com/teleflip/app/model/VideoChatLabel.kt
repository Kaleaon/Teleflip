package com.teleflip.app.model

/**
 * Display label for a chat video chat. TDLib carries
 * the state on `TdApi.Chat` (`videoChat.groupCallId`
 * non-zero when a video chat exists,
 * `videoChat.hasParticipants` when people are in it)
 * and keeps it live with `UpdateChatVideoChat`; it
 * was dropped everywhere, so nothing in the list
 * said a video chat is running. The model stores
 * the [NONE]/[EMPTY]/[LIVE] code. Slice 432:
 * `videoChat.defaultParticipantId` was likewise
 * dropped, so a chat that joins its video chat
 * as a chosen default participant (e.g. as the
 * channel) looked like one joining as yourself;
 * only its presence is stored, never the raw
 * sender id. Display only; rendering never
 * joins, opens, or marks anything read.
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

    /** Meta suffix when a default participant is set, or null. */
    fun defaultParticipantMetaSuffix(present: Boolean): String? = if (present) " · video chat default participant" else null

    /** Spoken form when a default participant is set, or null. */
    fun defaultParticipantContentDescription(present: Boolean): String? = if (present) "video chat default participant set" else null
}
