package com.teleflip.app.model

/**
 * Display label for a group where the signed-in
 * user may not change the group's name, photo
 * or description. `Chat.permissions.canChangeInfo`
 * was not read anywhere in the chat list, so
 * nothing warned a keypad user before they
 * opened group settings and found the fields
 * locked. The model stores the raw flag (groups
 * only, and only when basic messages are
 * allowed, so it never piles onto the read-only
 * marker); false renders nothing. Display only;
 * rendering it never marks anything read.
 */
object InfoLockedLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(isInfoLockedGroup: Boolean): String? = if (isInfoLockedGroup) " · info locked" else null

    /** Spoken form for accessibility, or null when allowed. */
    fun contentDescription(isInfoLockedGroup: Boolean): String? =
        if (isInfoLockedGroup) {
            "you cannot change this group's name, photo or description"
        } else {
            null
        }
}
