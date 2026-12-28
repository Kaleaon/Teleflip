package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for Joe's own role in a
 * supergroup/channel. `TdApi.Supergroup.status`
 * was not read anywhere, so the chat list gave
 * no hint which groups Joe runs. Only
 * administrator/creator render; plain
 * membership stays silent. Display only;
 * rendering it never marks anything read.
 */
object MyRoleLabel {
    /** 0 member/unknown, 1 administrator, 2 creator. */
    fun stateOf(
        isCreator: Boolean,
        isAdministrator: Boolean,
    ): Int =
        when {
            isCreator -> 2
            isAdministrator -> 1
            else -> 0
        }

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(myRoleState: Int): UiText? = contentDescription(myRoleState)?.let { UiText.resource(R.string.label_meta_suffix, it) }

    /** Spoken form for accessibility, or null for members. */
    fun contentDescription(myRoleState: Int): UiText? =
        when (myRoleState) {
            2 -> UiText.resource(R.string.label_my_role_you_are_the_creator)
            1 -> UiText.resource(R.string.label_my_role_you_are_an_admin)
            else -> null
        }
}
