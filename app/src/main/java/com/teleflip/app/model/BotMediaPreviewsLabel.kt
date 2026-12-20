package com.teleflip.app.model

/**
 * Display label for a bot with media
 * previews on its profile (slice 433).
 * TdApi.UserFullInfo.botInfo
 * .hasMediaPreviews was dropped
 * everywhere: BotInfo was only read for
 * its privacy-policy URL and manager
 * marker (slices 427-428), so a bot
 * whose profile carries preview media
 * looked exactly like one without. On a
 * keypad phone there is no bot profile
 * page to glance at before opening it,
 * so the chat list/profile carries the
 * marker. Positive-only -- unknown, not
 * a bot, or no previews renders
 * nothing. Display only; rendering it
 * never marks anything read and never
 * fetches the previews.
 */
object BotMediaPreviewsLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(botHasMediaPreviews: Boolean): String? = if (botHasMediaPreviews) " · bot has media previews" else null

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(botHasMediaPreviews: Boolean): String? = if (botHasMediaPreviews) "bot has media previews" else null
}
