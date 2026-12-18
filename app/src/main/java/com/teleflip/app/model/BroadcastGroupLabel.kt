package com.teleflip.app.model

/**
 * Display label for a broadcast group.
 * `TdApi.Supergroup.isBroadcastGroup` was not read
 * anywhere, so a keypad user had no hint this group
 * was a broadcast group rather than an ordinary
 * group. Display only; rendering it never marks
 * anything read.
 */
object BroadcastGroupLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(isBroadcastGroup: Boolean): String? = if (isBroadcastGroup) " \u00b7 broadcast group" else null

    /** Spoken form for accessibility, or null when off. */
    fun contentDescription(isBroadcastGroup: Boolean): String? =
        if (isBroadcastGroup) {
            "broadcast group"
        } else {
            null
        }
}
