package com.teleflip.app.model

/**
 * Display label for pending join requests. TDLib
 * carries the count on `TdApi.Chat`
 * (`pendingJoinRequests.totalCount`, null when
 * none) and keeps it live with
 * `UpdateChatPendingJoinRequests`; it was dropped
 * everywhere, so nothing in the list said people
 * are waiting to join. The model stores the raw
 * count. Display only.
 */
object PendingJoinRequestsLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(count: Int): String? =
        when {
            count == 1 -> " · 1 join request"
            count > 1 -> " · $count join requests"
            else -> null
        }

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(count: Int): String? =
        when {
            count == 1 -> "1 pending join request"
            count > 1 -> "$count pending join requests"
            else -> null
        }
}
