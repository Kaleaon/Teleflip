package com.teleflip.app.model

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
    fun metaSuffix(isOtherMessagesOffGroup: Boolean): String? = if (isOtherMessagesOffGroup) " · no stickers/GIFs" else null

    /** Spoken form for accessibility, or null when allowed. */
    fun contentDescription(isOtherMessagesOffGroup: Boolean): String? =
        if (isOtherMessagesOffGroup) {
            "you cannot send animations, games, stickers or dice " +
                "or use inline bots in this group"
        } else {
            null
        }
}
