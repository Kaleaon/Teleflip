package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a bot that requests
 * default administrator rights in
 * channels (slice 439). TdApi.UserFullInfo
 * .botInfo.defaultChannelAdministratorRights
 * was dropped everywhere: BotInfo was only
 * read for its privacy-policy URL, manager
 * marker, media previews, emoji-status
 * capability, menu button, affiliate
 * program, verification parameters and
 * default group administrator rights
 * (slices 427-428, 433-438), so a bot
 * asking to be made a channel admin by
 * default looked exactly like a bot that
 * asks for no such power. On a keypad
 * phone there is no bot profile page to
 * glance at before adding it to a channel,
 * so the chat list/profile carries the
 * marker. Presence only -- the individual
 * rights are never stored, shown, or
 * fetched. Positive-only -- unknown, not
 * a bot, or no default rights requested
 * renders nothing. Display only;
 * rendering it never marks anything read
 * and never grants any rights.
 */
object BotChannelAdminRightsLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(botChannelAdminRights: Boolean): UiText? =
        if (botChannelAdminRights) {
            UiText.resource(R.string.label_bot_channel_admin_rights_bot_requests_channel_admin_rights)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(botChannelAdminRights: Boolean): UiText? =
        if (botChannelAdminRights) {
            UiText.resource(R.string.label_bot_channel_admin_rights_bot_requests_channel_admin_rights_2)
        } else {
            null
        }
}
