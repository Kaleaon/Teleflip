package com.teleflip.app.model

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
    fun metaSuffix(myRoleState: Int): String? = contentDescription(myRoleState)?.let { " \u00b7 $it" }

    /** Spoken form for accessibility, or null for members. */
    fun contentDescription(myRoleState: Int): String? =
        when (myRoleState) {
            2 -> "you are the creator"
            1 -> "you are an admin"
            else -> null
        }
}
