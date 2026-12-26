package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a supergroup/channel
 * that may carry sponsored messages
 * (slice 366). TdApi.SupergroupFullInfo
 * .canHaveSponsoredMessages was dropped
 * everywhere: the FullInfo update only
 * extracted counts and a few flags, so a
 * channel that can show sponsored posts
 * looked exactly like one that cannot,
 * and a flip-phone user had no cue that
 * some posts may be ads. Positive-only --
 * false is unknown or not eligible and
 * renders nothing, so no chat is falsely
 * marked as carrying sponsored posts.
 * Display only; rendering it never marks
 * anything read and never opens an ad.
 */
object SponsoredMessagesLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(canHaveSponsoredMessages: Boolean): UiText? =
        if (canHaveSponsoredMessages) {
            UiText.resource(R.string.label_sponsored_messages_may_show_sponsored_posts)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when not sponsored. */
    fun contentDescription(canHaveSponsoredMessages: Boolean): UiText? =
        if (canHaveSponsoredMessages) {
            UiText.resource(R.string.label_sponsored_messages_may_show_sponsored_posts_2)
        } else {
            null
        }
}
