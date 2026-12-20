package com.teleflip.app.model

/**
 * Display label for a bot that can
 * manage emoji status (slice 434).
 * TdApi.UserFullInfo.botInfo
 * .canManageEmojiStatus was dropped
 * everywhere: BotInfo was only read for
 * its privacy-policy URL, manager
 * marker and media previews (slices
 * 427-428, 433), so a bot able to set
 * or change emoji status looked exactly
 * like one that cannot. On a keypad
 * phone there is no bot profile page to
 * glance at before opening it, so the
 * chat list/profile carries the marker.
 * Positive-only -- unknown, not a bot,
 * or cannot manage renders nothing.
 * Display only; rendering it never
 * marks anything read and never changes
 * any emoji status.
 */
object BotEmojiStatusLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(botCanManageEmojiStatus: Boolean): String? = if (botCanManageEmojiStatus) " · bot can manage emoji status" else null

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(botCanManageEmojiStatus: Boolean): String? = if (botCanManageEmojiStatus) "bot can manage emoji status" else null
}
