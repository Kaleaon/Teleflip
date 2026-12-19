package com.teleflip.app.model

/**
 * Display label for a direct-chat
 * partner who keeps forwards private
 * (slice 387). TdApi.UserFullInfo
 * .hasPrivateForwards was dropped
 * everywhere: the FullInfo update
 * only extracted a few flags, so a
 * partner whose forwarded messages
 * do not link back to them looked
 * exactly like one whose do.
 * Positive-only -- linkable or
 * unknown renders nothing, so no
 * chat is falsely marked. Display
 * only; rendering it never marks
 * anything read or changes the
 * privacy setting.
 */
object PrivateForwardsLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(privateForwards: Boolean): String? = if (privateForwards) " · private forwards" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(privateForwards: Boolean): String? = if (privateForwards) "forwards from them are private" else null
}
