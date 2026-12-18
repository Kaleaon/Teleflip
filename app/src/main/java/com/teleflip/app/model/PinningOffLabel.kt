package com.teleflip.app.model

/**
 * Display label for a group where the signed-in
 * user may not pin messages.
 * `Chat.permissions.canPinMessages` was not read
 * anywhere in the chat list, so nothing warned a
 * keypad user before they tried to pin a message
 * and found the action unavailable. The model
 * stores the raw flag (groups only, and only
 * when basic messages are allowed, so it never
 * piles onto the read-only marker); false
 * renders nothing. Display only; rendering it
 * never marks anything read.
 */
object PinningOffLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(isPinningOffGroup: Boolean): String? = if (isPinningOffGroup) " · no pinning" else null

    /** Spoken form for accessibility, or null when pinning is allowed. */
    fun contentDescription(isPinningOffGroup: Boolean): String? =
        if (isPinningOffGroup) {
            "you cannot pin messages in this group"
        } else {
            null
        }
}
