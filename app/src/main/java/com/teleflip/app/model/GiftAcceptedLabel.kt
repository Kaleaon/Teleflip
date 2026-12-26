package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a supergroup/channel
 * that can receive a gift (slice 365).
 * TdApi.SupergroupFullInfo.canSendGift
 * was dropped everywhere: the FullInfo
 * update only extracted counts and a few
 * flags, so a channel gifts can actually
 * be sent to looked exactly like one
 * where they cannot, and a flip-phone
 * user had no cue before trying.
 * Positive-only -- false is unknown or
 * not eligible and renders nothing, so
 * no chat is falsely marked giftable.
 * Display only; rendering it never marks
 * anything read and never sends a gift.
 */
object GiftAcceptedLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(canSendGift: Boolean): UiText? = if (canSendGift) UiText.resource(R.string.label_gift_accepted_gifts_accepted) else null

    /** Spoken form for accessibility, or null when not giftable. */
    fun contentDescription(canSendGift: Boolean): UiText? = if (canSendGift) UiText.resource(R.string.label_gift_accepted_gifts_accepted_2) else null
}
