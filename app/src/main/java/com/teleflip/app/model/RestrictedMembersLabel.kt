package com.teleflip.app.model

/**
 * Display label for restricted members
 * in a supergroup (slice 362).
 * TdApi.SupergroupFullInfo
 * .restrictedCount was dropped
 * everywhere: the FullInfo update only
 * extracted paid-message stars and a few
 * flags, so a group where members are
 * currently restricted looked exactly
 * like one with none, and a flip-phone
 * user moderating or watching a group
 * had no cue restrictions were in force.
 * Zero (or unknown) renders nothing.
 * Display only; rendering it never marks
 * anything read and never restricts or
 * unrestricts anyone.
 */
object RestrictedMembersLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(restrictedCount: Int): String? = contentDescription(restrictedCount)?.let { " · $it" }

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(restrictedCount: Int): String? =
        when {
            restrictedCount <= 0 -> null
            restrictedCount == 1 -> "1 restricted member"
            else -> "$restrictedCount restricted members"
        }
}
