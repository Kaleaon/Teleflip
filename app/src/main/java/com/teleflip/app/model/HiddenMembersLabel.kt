package com.teleflip.app.model

/**
 * Display label for a supergroup whose member
 * list is hidden (slice 353).
 * TdApi.SupergroupFullInfo.hasHiddenMembers was
 * dropped everywhere: UpdateSupergroupFullInfo
 * only extracted slow-mode and paid-message
 * stars, so a group where the member list is
 * hidden from ordinary members looked exactly
 * like one where Joe could browse who is in it.
 * Positive-only -- visible members are the
 * ordinary case and render nothing. Display
 * only; rendering it never marks anything read.
 */
object HiddenMembersLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasHiddenMembers: Boolean): String? = if (hasHiddenMembers) " \u00b7 members hidden" else null

    /** Spoken form for accessibility, or null when visible. */
    fun contentDescription(hasHiddenMembers: Boolean): String? = if (hasHiddenMembers) "member list hidden" else null
}
