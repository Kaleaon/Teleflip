package com.teleflip.app.model

/**
 * Display label for a bot that requests
 * default administrator rights in groups
 * (slice 438). TdApi.UserFullInfo.botInfo
 * .defaultGroupAdministratorRights was
 * dropped everywhere: BotInfo was only
 * read for its privacy-policy URL, manager
 * marker, media previews, emoji-status
 * capability, menu button, affiliate
 * program and verification parameters
 * (slices 427-428, 433-437), so a bot
 * asking to be made a group admin by
 * default looked exactly like a bot that
 * asks for no such power. On a keypad
 * phone there is no bot profile page to
 * glance at before adding it to a group,
 * so the chat list/profile carries the
 * marker. Presence only -- the individual
 * rights are never stored, shown, or
 * fetched. Positive-only -- unknown, not
 * a bot, or no default rights requested
 * renders nothing. Display only;
 * rendering it never marks anything read
 * and never grants any rights.
 */
object BotGroupAdminRightsLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(botGroupAdminRights: Boolean): String? = if (botGroupAdminRights) " · bot requests group admin rights" else null

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(botGroupAdminRights: Boolean): String? = if (botGroupAdminRights) "bot requests group admin rights" else null
}
