package com.teleflip.app.model

/**
 * Display label for pending requests to add a
 * chat to this chat's community (slice 486).
 * TdApi.CommunityFullInfo.addChatRequestCount
 * was dropped everywhere, so a community with
 * chats waiting to be added looked exactly
 * like one with none waiting. Distinct from
 * the supergroup pending join-request count.
 * Positive-only -- zero or unknown renders
 * nothing. Display only; rendering it never
 * marks anything read or opens the chat.
 */
object CommunityAddChatRequestsLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(count: Int): String? =
        when {
            count == 1 -> " · 1 community add-chat request"
            count > 1 -> " · $count community add-chat requests"
            else -> null
        }

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(count: Int): String? =
        when {
            count == 1 -> "1 pending community add-chat request"
            count > 1 -> "$count pending community add-chat requests"
            else -> null
        }
}
