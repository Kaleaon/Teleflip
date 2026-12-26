package com.teleflip.app.model

import com.teleflip.app.R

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
    fun metaSuffix(isBroadcastGroup: Boolean): UiText? = if (isBroadcastGroup) UiText.resource(R.string.label_broadcast_group_broadcast_group) else null

    /** Spoken form for accessibility, or null when off. */
    fun contentDescription(isBroadcastGroup: Boolean): UiText? =
        if (isBroadcastGroup) {
            UiText.resource(R.string.label_broadcast_group_broadcast_group_2)
        } else {
            null
        }
}
