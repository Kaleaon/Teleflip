package com.teleflip.app.model

import com.teleflip.app.R
import org.drinkless.tdlib.TdApi

/**
 * Display label for a group/channel that
 * has a primary invite link (slice 483).
 * TdApi.BasicGroupFullInfo.inviteLink and
 * TdApi.SupergroupFullInfo.inviteLink were
 * dropped by both full-info folds (the
 * supergroup one was only read as a profile
 * username fallback), so a group with a
 * shareable primary link looked exactly
 * like one without. Only presence is kept
 * -- the link text itself is never stored
 * on the chat model or in the cache.
 * Positive-only -- no link known renders
 * nothing, so no chat is falsely marked
 * shareable. Display only; rendering it
 * never marks anything read, fetches a
 * link, or opens one.
 */
object PrimaryInviteLinkLabel {
    /** True when [link] is a usable primary invite link. */
    fun present(link: TdApi.ChatInviteLink?): Boolean = link != null && !link.inviteLink.isNullOrBlank() && !link.isRevoked

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasPrimaryInviteLink: Boolean): UiText? = if (hasPrimaryInviteLink) UiText.resource(R.string.label_primary_invite_link_invite_link) else null

    /** Spoken form for accessibility, or null when absent. */
    fun contentDescription(hasPrimaryInviteLink: Boolean): UiText? =
        if (hasPrimaryInviteLink) {
            UiText.resource(R.string.label_primary_invite_link_has_invite_link)
        } else {
            null
        }
}
