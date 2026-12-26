package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a group where the signed-in
 * user may not invite new members.
 * `Chat.permissions.canInviteUsers` was not read
 * anywhere in the chat list, so nothing warned a
 * keypad user before they tried to add someone
 * and found the action unavailable. The model
 * stores the raw flag (groups only, and only
 * when basic messages are allowed, so it never
 * piles onto the read-only marker); false
 * renders nothing. Display only; rendering it
 * never marks anything read.
 */
object InvitesOffLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(isInvitesOffGroup: Boolean): UiText? = if (isInvitesOffGroup) UiText.resource(R.string.label_invites_off_no_invites) else null

    /** Spoken form for accessibility, or null when invites are allowed. */
    fun contentDescription(isInvitesOffGroup: Boolean): UiText? =
        if (isInvitesOffGroup) {
            UiText.resource(R.string.label_invites_off_you_cannot_invite_users_to)
        } else {
            null
        }
}
