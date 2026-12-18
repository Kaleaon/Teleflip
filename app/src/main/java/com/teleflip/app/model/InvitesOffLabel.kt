package com.teleflip.app.model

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
    fun metaSuffix(isInvitesOffGroup: Boolean): String? = if (isInvitesOffGroup) " · no invites" else null

    /** Spoken form for accessibility, or null when invites are allowed. */
    fun contentDescription(isInvitesOffGroup: Boolean): String? =
        if (isInvitesOffGroup) {
            "you cannot invite users to this group"
        } else {
            null
        }
}
