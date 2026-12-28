package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a chat's secondary username,
 * from `TdApi.Usernames.secondaryUsername`
 * (slice 462), folded by PresenceFlow for
 * supergroups and UserCacheFlow for direct
 * chats beside the public username. Only its
 * presence renders; the secondary name itself
 * is never stored or shown. Display only;
 * rendering it never marks read.
 */
object SecondaryUsernameLabel {
    /** True when a usable secondary username exists. */
    fun hasSecondary(secondaryUsername: String?): Boolean = PublicUsernameLabel.normalize(secondaryUsername?.let { arrayOf(it) }).isNotEmpty()

    /** Meta-line suffix for a secondary username, or null. */
    fun metaSuffix(hasSecondaryUsername: Boolean): UiText? =
        if (hasSecondaryUsername) {
            UiText.resource(R.string.label_secondary_username_secondary_username)
        } else {
            null
        }

    /** Spoken form for a secondary username, or null. */
    fun contentDescription(hasSecondaryUsername: Boolean): UiText? =
        if (hasSecondaryUsername) {
            UiText.resource(R.string.label_secondary_username_has_a_secondary_username)
        } else {
            null
        }
}
