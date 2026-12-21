package com.teleflip.app.model

/**
 * Display label for a bot with a
 * description photo (slice 444).
 * TdApi.UserFullInfo.botInfo.photo was
 * dropped everywhere: BotInfo was only
 * read for its text, commands and
 * capability markers (slices 427-443),
 * so a bot whose empty-chat page leads
 * with a photo looked exactly like one
 * with text only. On a keypad phone
 * there is no empty-chat page to glance
 * at, so the chat list/profile carries
 * the marker. Presence only -- the
 * photo itself is never stored, shown,
 * or fetched. Positive-only -- unknown,
 * not a bot, or no photo renders
 * nothing. Display only; rendering it
 * never marks anything read and never
 * opens the bot or chat.
 */
object BotDescriptionPhotoLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(botHasDescriptionPhoto: Boolean): String? = if (botHasDescriptionPhoto) " · bot has description photo" else null

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(botHasDescriptionPhoto: Boolean): String? = if (botHasDescriptionPhoto) "bot has description photo" else null
}
