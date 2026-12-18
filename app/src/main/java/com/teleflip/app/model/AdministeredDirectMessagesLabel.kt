package com.teleflip.app.model

/**
 * Display label for a direct-messages group the
 * user administers. `TdApi.Supergroup
 * .isAdministeredDirectMessagesGroup` was not
 * read anywhere, so a keypad user had no hint
 * this direct-messages group is theirs to run.
 * Display only; rendering it never marks
 * anything read.
 */
object AdministeredDirectMessagesLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(isAdministered: Boolean): String? = if (isAdministered) " \u00b7 admin direct messages" else null

    /** Spoken form for accessibility, or null when off. */
    fun contentDescription(isAdministered: Boolean): String? =
        if (isAdministered) {
            "admin direct messages"
        } else {
            null
        }
}
