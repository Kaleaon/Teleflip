package com.teleflip.app.model

import org.drinkless.tdlib.TdApi

/**
 * Display label for a group/channel
 * whose primary invite link has
 * members whose subscription expired
 * (slice 515). `TdApi.ChatInviteLink`
 * `.expiredMemberCount` was dropped
 * by both full-info folds -- slices
 * 483, 512 and 513 kept presence,
 * paid and expiry only, so lapsed
 * paid members were invisible in the
 * chat list. Only the count is kept
 * -- the link text is never stored.
 * Positive-only: unknown, no link,
 * or nobody lapsed renders nothing.
 * Display only; rendering it never
 * marks anything read, fetches a
 * link, or opens one.
 */
object InviteLinkExpiredMembersLabel {
    /** Expired-member count of a usable link, else 0. */
    fun countOf(link: TdApi.ChatInviteLink?): Int =
        if (PrimaryInviteLinkLabel.present(link) && (link?.expiredMemberCount ?: 0) > 0) {
            link?.expiredMemberCount ?: 0
        } else {
            0
        }

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(inviteLinkExpiredMemberCount: Int): String? = label(inviteLinkExpiredMemberCount)?.let { " · $it" }

    /** Spoken form for accessibility, or null when absent. */
    fun contentDescription(inviteLinkExpiredMemberCount: Int): String? = label(inviteLinkExpiredMemberCount)

    private fun label(count: Int): String? =
        when {
            count <= 0 -> null
            count == 1 -> "1 expired invite member"
            else -> "$count expired invite members"
        }
}
