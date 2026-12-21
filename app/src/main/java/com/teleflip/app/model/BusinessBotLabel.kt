package com.teleflip.app.model

/**
 * Display labels for business bots, in two places.
 * On a message, TDLib carries the bot's user id in
 * `Message.senderBusinessBotUserId` (0 when the sender
 * sent it themselves), so a business-bot reply looked
 * hand-typed. On a chat, `TdApi.Chat.businessBotManageBar`
 * is non-null only when a business bot is connected and
 * `UpdateChatBusinessBotManageBar` keeps it live; the
 * model stores only whether the bar is present.
 * Slice 449 also stores the bar's isBotPaused:
 * a paused business bot will not reply, but
 * looked exactly like an active one. Slice 459
 * also stores canBotReply == false while not
 * paused: an apparently active bot that still
 * cannot reply. The bot
 * id and manage URL are never stored or shown.
 * Display only; rendering never marks read,
 * opens the manage URL, or unpauses anything.
 */
object BusinessBotLabel {
    /**
     * Meta-line suffix appended after the time, e.g.
     * " · via business bot" — or null when no business
     * bot sent the message.
     */
    fun metaSuffix(senderBusinessBotUserId: Long): String? = if (senderBusinessBotUserId > 0L) " · via business bot" else null

    /** Spoken form for accessibility, or null if none. */
    fun contentDescription(senderBusinessBotUserId: Long): String? =
        if (senderBusinessBotUserId > 0L) {
            "sent via a business bot"
        } else {
            null
        }

    /** Chat-list meta suffix after the time, or null. */
    fun metaSuffix(hasBusinessBotManageBar: Boolean): String? = if (hasBusinessBotManageBar) " · business bot" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasBusinessBotManageBar: Boolean): String? = if (hasBusinessBotManageBar) "has business bot" else null

    /** Chat-list meta suffix for a paused bot, or null. */
    fun pausedMetaSuffix(businessBotPaused: Boolean): String? = if (businessBotPaused) " · business bot paused" else null

    /** Spoken form for a paused bot, or null when none. */
    fun pausedContentDescription(businessBotPaused: Boolean): String? = if (businessBotPaused) "business bot paused" else null

    /** Chat-list meta suffix for a bot that can't reply, or null. */
    fun cannotReplyMetaSuffix(businessBotCannotReply: Boolean): String? = if (businessBotCannotReply) " · business bot can't reply" else null

    /** Spoken form for a bot that can't reply, or null when none. */
    fun cannotReplyContentDescription(businessBotCannotReply: Boolean): String? = if (businessBotCannotReply) "business bot can't reply" else null
}
