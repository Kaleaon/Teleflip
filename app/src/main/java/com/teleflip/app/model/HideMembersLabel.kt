package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a group whose
 * member list can be hidden (slice 371).
 * TdApi.SupergroupFullInfo.canHideMembers
 * was dropped everywhere (and the basic-
 * group twin until slice 471): the FullInfo
 * update only extracted counts and a few
 * flags, so a group where the user holds
 * the right to hide its member list looked
 * exactly like one where they do not, and
 * a flip-phone user had no cue the option
 * exists. Positive-only -- cannot hide or
 * unknown renders nothing, so no chat is
 * falsely marked hideable. Display only;
 * rendering it never marks anything read.
 */
object HideMembersLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(canHideMembers: Boolean): UiText? = if (canHideMembers) UiText.resource(R.string.label_hide_members_can_hide_members) else null

    /** Spoken form for accessibility, or null when cannot hide. */
    fun contentDescription(canHideMembers: Boolean): UiText? =
        if (canHideMembers) {
            UiText.resource(R.string.label_hide_members_you_can_hide_the_member)
        } else {
            null
        }
}
