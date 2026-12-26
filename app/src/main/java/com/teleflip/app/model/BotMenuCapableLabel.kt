package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a bot that can be added
 * to the attachment menu (slice 422).
 * TdApi.UserTypeBot.canBeAddedToAttachmentMenu
 * was dropped everywhere: only the already-
 * added state (User.addedToAttachmentMenu,
 * AttachmentMenuLabel) and the other bot
 * markers (slices 413-421) were folded in, so
 * a bot eligible for the attachment menu
 * looked exactly like one that can never be
 * added. On a keypad phone there is no bot
 * profile page to glance at before opening
 * it, so the chat list/profile carries the
 * marker. Positive-only -- unknown, not a
 * bot, or cannot be added renders nothing,
 * so no bot is falsely marked. Display only;
 * rendering it never marks anything read and
 * never adds the bot anywhere.
 */
object BotMenuCapableLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(botCanJoinAttachmentMenu: Boolean): UiText? =
        if (botCanJoinAttachmentMenu) {
            UiText.resource(R.string.label_bot_menu_capable_can_join_attachment_menu)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(botCanJoinAttachmentMenu: Boolean): UiText? =
        if (botCanJoinAttachmentMenu) {
            UiText.resource(R.string.label_bot_menu_capable_can_join_attachment_menu_2)
        } else {
            null
        }
}
