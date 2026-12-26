package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a group where the signed-in
 * user may not send animations, games,
 * stickers or dice or use inline bots.
 * `Chat.permissions.canSendOtherMessages` was
 * not read anywhere in the chat list, so
 * nothing warned a keypad user before they
 * tried to send a sticker and found the action
 * unavailable. The model stores the raw flag
 * (groups only, and only when basic messages
 * are allowed, so it never piles onto the
 * read-only marker); false renders nothing.
 * Display only; rendering it never marks
 * anything read.
 */
object OtherMessagesOffLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(isOtherMessagesOffGroup: Boolean): UiText? =
        if (isOtherMessagesOffGroup) {
            UiText.resource(R.string.label_other_messages_off_no_stickers_gifs)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when allowed. */
    fun contentDescription(isOtherMessagesOffGroup: Boolean): UiText? =
        if (isOtherMessagesOffGroup) {
            UiText.resource(R.string.label_other_messages_off_you_cannot_send_animations_games)
        } else {
            null
        }
}
