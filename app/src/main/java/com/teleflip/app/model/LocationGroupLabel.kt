package com.teleflip.app.model

/**
 * Display label for a supergroup tied to a
 * location. `TdApi.Supergroup.hasLocation`
 * was not read anywhere, so a keypad user had
 * no hint a group was a nearby/location group
 * rather than an ordinary one. Display only;
 * rendering it never marks anything read.
 */
object LocationGroupLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasLocation: Boolean): String? = if (hasLocation) " \u00b7 location group" else null

    /** Spoken form for accessibility, or null when off. */
    fun contentDescription(hasLocation: Boolean): String? =
        if (hasLocation) {
            "location group"
        } else {
            null
        }
}
