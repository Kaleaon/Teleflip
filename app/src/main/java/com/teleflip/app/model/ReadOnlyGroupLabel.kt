package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a group the signed-in user
 * cannot post in. `Chat.permissions` was dropped
 * in chat-list populate and `UpdateChatPermissions`
 * was not dispatched, so nothing in the chat list
 * warned a keypad user before they opened a group
 * and typed a message they cannot send. The model
 * stores the raw flag (groups only: channels would
 * tag every broadcast the user does not own);
 * false renders nothing. Display only; rendering
 * it never marks anything read.
 */
object ReadOnlyGroupLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(isReadOnlyGroup: Boolean): UiText? = if (isReadOnlyGroup) UiText.resource(R.string.label_read_only_group_read_only) else null

    /** Spoken form for accessibility, or null when writable. */
    fun contentDescription(isReadOnlyGroup: Boolean): UiText? =
        if (isReadOnlyGroup) {
            UiText.resource(R.string.label_read_only_group_read_only_group_cannot_send)
        } else {
            null
        }
}
