package com.teleflip.app.model

/**
 * Display label for a direct chat whose user is
 * not accessible. `TdApi.User.haveAccess` was
 * dropped everywhere: when it is false only
 * minimal info about the user is available and
 * no actions can be performed with them, so the
 * chat list should warn before Joe opens the
 * chat expecting it to work. Stored inverted as
 * `isInaccessibleUser` so the false default
 * means accessible. Display only; rendering it
 * never marks anything read.
 */
object UserAccessLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(isInaccessibleUser: Boolean): String? = if (isInaccessibleUser) " · no access" else null

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(isInaccessibleUser: Boolean): String? = if (isInaccessibleUser) "user not accessible" else null
}
