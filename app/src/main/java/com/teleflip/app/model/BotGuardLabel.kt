package com.teleflip.app.model

/**
 * Display label for a guard bot (slice 420).
 * TdApi.UserTypeBot.isGuard was dropped
 * everywhere: only isBot (slice 344) and the
 * group/location/business/manage/topics markers
 * (slices 413-419) were folded in, so a bot
 * acting as a supergroup guard looked exactly
 * like an ordinary bot. This is distinct from
 * hasGuardBot, which marks the supergroup that
 * has a guard bot. On a keypad phone there is
 * no bot profile page to glance at before
 * opening it, so the chat list/profile carries
 * the marker. Positive-only -- unknown, not a
 * bot, or not a guard renders nothing, so no
 * bot is falsely marked. Display only;
 * rendering it never marks anything read and
 * never changes a setting.
 */
object BotGuardLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(botIsGuard: Boolean): String? = if (botIsGuard) " · guard bot" else null

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(botIsGuard: Boolean): String? = if (botIsGuard) "guard bot" else null
}
