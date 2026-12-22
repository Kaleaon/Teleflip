package com.teleflip.app.model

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
    fun metaSuffix(isChannelPost: Boolean): String? = if (isChannelPost) " \u00b7 channel post" else null

    /** Spoken form for accessibility, or null if none. */
    fun contentDescription(isChannelPost: Boolean): String? =
        if (isChannelPost) {
            "channel post"
        } else {
            null
        }
}
