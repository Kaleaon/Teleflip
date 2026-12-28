package com.teleflip.app.model

import com.teleflip.app.R
import org.drinkless.tdlib.TdApi

/**
 * Display label for a group/channel whose
 * primary invite link is a paid
 * subscription link (slice 512).
 * `TdApi.ChatInviteLink`
 * `.subscriptionPricing` was dropped by
 * both full-info folds -- slice 483 kept
 * only that a primary invite link exists,
 * so a link that charges Stars to join
 * looked exactly like a free one, and a
 * flip-phone user sharing or following it
 * had no cue it costs anything. Only
 * presence is kept -- the price and
 * period are never stored on the chat
 * model or in the cache. Positive-only:
 * unknown, no link, or a free link renders
 * nothing. Display only; rendering it
 * never marks anything read, fetches a
 * link, or opens one.
 */
object PaidInviteLinkLabel {
    /** True when [link] is a usable paid invite link. */
    fun isPaid(link: TdApi.ChatInviteLink?): Boolean = PrimaryInviteLinkLabel.present(link) && link?.subscriptionPricing != null

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasPaidInviteLink: Boolean): UiText? = if (hasPaidInviteLink) UiText.resource(R.string.label_paid_invite_link_paid_invite_link) else null

    /** Spoken form for accessibility, or null when absent. */
    fun contentDescription(hasPaidInviteLink: Boolean): UiText? =
        if (hasPaidInviteLink) {
            UiText.resource(R.string.label_paid_invite_link_has_paid_invite_link)
        } else {
            null
        }
}
