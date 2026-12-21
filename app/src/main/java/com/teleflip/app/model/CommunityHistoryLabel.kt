package com.teleflip.app.model

/**
 * Display label for a community chat whose
 * history cannot be viewed (slice 485).
 * TdApi.CommunityChat.canViewHistory was
 * dropped everywhere, so a chat whose
 * history is closed to viewers looked
 * exactly like one whose history is open.
 * Positive-only -- history viewable or
 * unknown renders nothing, so no chat is
 * falsely marked closed. Display only;
 * rendering it never marks anything read
 * or opens the chat.
 */
object CommunityHistoryLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(communityHistoryHidden: Boolean): String? = if (communityHistoryHidden) " · community history hidden" else null

    /** Spoken form for accessibility, or null when absent. */
    fun contentDescription(communityHistoryHidden: Boolean): String? = if (communityHistoryHidden) "community history hidden" else null
}
