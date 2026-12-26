package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a bot the current user
 * can edit (slice 440). TdApi.UserFullInfo
 * .botInfo.editCommandsLink,
 * editDescriptionLink,
 * editDescriptionMediaLink and
 * editSettingsLink were dropped everywhere:
 * BotInfo was only read for its
 * privacy-policy URL, manager marker, media
 * previews, emoji-status capability, menu
 * button, affiliate program, verification
 * parameters and default group/channel
 * administrator rights (slices 427-428,
 * 433-439), so a bot the user owns or can
 * configure looked exactly like any other
 * bot. TDLib only supplies these edit links
 * when the current user can edit the bot,
 * so their presence is the marker. On a
 * keypad phone there is no bot profile page
 * to glance at, so the chat list/profile
 * carries it. Presence only -- the links
 * themselves are never stored, shown,
 * fetched, or opened. Positive-only --
 * unknown, not a bot, or no edit links
 * renders nothing. Display only; rendering
 * it never marks anything read.
 */
object BotEditableLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(botCanEdit: Boolean): UiText? = if (botCanEdit) UiText.resource(R.string.label_bot_editable_bot_you_can_edit) else null

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(botCanEdit: Boolean): UiText? = if (botCanEdit) UiText.resource(R.string.label_bot_editable_bot_you_can_edit_2) else null
}
