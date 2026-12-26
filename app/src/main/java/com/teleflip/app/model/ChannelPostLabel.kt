package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a channel post. TDLib carries this
 * in `Message.isChannelPost`; the flag was dropped
 * everywhere, so a channel post auto-forwarded into a
 * discussion group looked like an ordinary member
 * message. Display only; rendering it never marks
 * anything read.
 */
object ChannelPostLabel {
    /**
     * Meta-line suffix appended after the time, e.g.
     * " \u00b7 channel post" \u2014 or null for an
     * ordinary message.
     */
    fun metaSuffix(isChannelPost: Boolean): UiText? = if (isChannelPost) UiText.resource(R.string.label_channel_post_channel_post) else null

    /** Spoken form for accessibility, or null if none. */
    fun contentDescription(isChannelPost: Boolean): UiText? =
        if (isChannelPost) {
            UiText.resource(R.string.label_channel_post_channel_post_2)
        } else {
            null
        }
}
