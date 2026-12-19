package com.teleflip.app.model

/**
 * Display label for a direct chat whose user
 * is a deleted account. `TdApi.User.type`
 * was dropped everywhere, so a deleted
 * account (UserTypeDeleted) looked like any
 * ordinary user in the chat list, with
 * nobody on the other end. Display only;
 * rendering it never marks anything read.
 */
object DeletedAccountLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(isDeletedAccount: Boolean): String? = if (isDeletedAccount) " · deleted account" else null

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(isDeletedAccount: Boolean): String? = if (isDeletedAccount) "deleted account" else null
}
