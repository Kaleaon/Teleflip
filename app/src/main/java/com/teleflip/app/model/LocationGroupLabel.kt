package com.teleflip.app.model

import com.teleflip.app.R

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
    fun metaSuffix(hasLocation: Boolean): UiText? = if (hasLocation) UiText.resource(R.string.label_location_group_location_group) else null

    /** Spoken form for accessibility, or null when off. */
    fun contentDescription(hasLocation: Boolean): UiText? =
        if (hasLocation) {
            UiText.resource(R.string.label_location_group_location_group_2)
        } else {
            null
        }
}
