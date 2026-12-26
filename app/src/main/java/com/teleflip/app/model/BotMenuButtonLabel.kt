package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a bot with a menu
 * button (slice 435). TdApi.UserFullInfo
 * .botInfo.menuButton was dropped
 * everywhere: BotInfo was only read for
 * its privacy-policy URL, manager
 * marker, media previews and emoji-status
 * capability (slices 427-428, 433-434),
 * so a bot offering a menu button (a web
 * app or command menu beside the message
 * box) looked exactly like one without.
 * On a keypad phone there is no bot
 * profile page to glance at before
 * opening it, so the chat list/profile
 * carries the marker. Presence only --
 * the button text and URL are never
 * stored, shown, or fetched. Positive-
 * only -- unknown, not a bot, or no menu
 * button renders nothing. Display only;
 * rendering it never marks anything read
 * and never opens the menu button.
 */
object BotMenuButtonLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(botHasMenuButton: Boolean): UiText? = if (botHasMenuButton) UiText.resource(R.string.label_bot_menu_button_bot_has_menu_button) else null

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(botHasMenuButton: Boolean): UiText? =
        if (botHasMenuButton) {
            UiText.resource(R.string.label_bot_menu_button_bot_has_menu_button_2)
        } else {
            null
        }
}
