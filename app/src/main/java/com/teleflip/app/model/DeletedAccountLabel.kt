package com.teleflip.app.model

import com.teleflip.app.R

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
    fun metaSuffix(isDeletedAccount: Boolean): UiText? = if (isDeletedAccount) UiText.resource(R.string.label_deleted_account_deleted_account) else null

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(isDeletedAccount: Boolean): UiText? =
        if (isDeletedAccount) {
            UiText.resource(R.string.label_deleted_account_deleted_account_2)
        } else {
            null
        }
}
