package com.teleflip.app.model

/**
 * Display label for a supergroup/channel
 * protected by a guard bot (slice 368).
 * TdApi.SupergroupFullInfo.guardBotUserId
 * was dropped everywhere: the FullInfo
 * update only extracted counts and a few
 * flags, so a group whose joiners are
 * screened by a guard bot looked exactly
 * like one with no such screening, and a
 * flip-phone user had no cue why joining
 * might involve a bot check. Positive-only
 * -- no guard bot known renders nothing,
 * so no chat is falsely marked guarded.
 * Display only; rendering it never marks
 * anything read and never contacts the bot.
 */
object GuardBotLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasGuardBot: Boolean): String? = if (hasGuardBot) " · guard bot" else null

    /** Spoken form for accessibility, or null when unguarded. */
    fun contentDescription(hasGuardBot: Boolean): String? = if (hasGuardBot) "guard bot" else null
}
