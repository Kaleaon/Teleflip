package com.teleflip.app.model

/**
 * Display label for banned members
 * in a supergroup (slice 363).
 * TdApi.SupergroupFullInfo
 * .bannedCount was dropped
 * everywhere: the FullInfo update only
 * extracted paid-message stars and a few
 * flags, so a group where members are
 * currently banned looked exactly
 * like one with none, and a flip-phone
 * user moderating or watching a group
 * had no cue bans were in force.
 * Zero (or unknown) renders nothing.
 * Display only; rendering it never marks
 * anything read and never bans or
 * unbans anyone.
 */
object BannedMembersLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(bannedCount: Int): String? = contentDescription(bannedCount)?.let { " · $it" }

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(bannedCount: Int): String? =
        when {
            bannedCount <= 0 -> null
            bannedCount == 1 -> "1 banned member"
            else -> "$bannedCount banned members"
        }
}
