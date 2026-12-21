package com.teleflip.app.model

/**
 * Display label for a bot with a
 * description animation (slice 445).
 * TdApi.UserFullInfo.botInfo.animation
 * was dropped everywhere: BotInfo was
 * only read for its text, commands and
 * capability markers (slices 427-444),
 * so a bot whose empty-chat page leads
 * with an animation looked exactly like
 * one with text only. On a keypad phone
 * there is no empty-chat page to glance
 * at, so the chat list/profile carries
 * the marker. Presence only -- the
 * animation itself is never stored,
 * shown, or fetched. Positive-only --
 * unknown, not a bot, or no animation
 * renders nothing. Display only;
 * rendering it never marks anything
 * read and never opens the bot or chat.
 */
object BotDescriptionAnimationLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(botHasDescriptionAnimation: Boolean): String? = if (botHasDescriptionAnimation) " · bot has description animation" else null

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(botHasDescriptionAnimation: Boolean): String? = if (botHasDescriptionAnimation) "bot has description animation" else null
}
