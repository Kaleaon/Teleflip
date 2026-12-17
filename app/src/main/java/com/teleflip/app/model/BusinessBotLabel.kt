package com.teleflip.app.model

/**
 * Display label for a message sent through a business bot.
 * TDLib carries the bot's user id in
 * `Message.senderBusinessBotUserId` (0 when the sender
 * sent it themselves); the value was dropped everywhere,
 * so a business-bot reply looked hand-typed. Display only.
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
}
