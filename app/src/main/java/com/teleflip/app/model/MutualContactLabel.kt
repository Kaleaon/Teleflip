package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a direct chat whose user is
 * a mutual contact. `TdApi.User.isMutualContact`
 * was not read anywhere: UserCacheFlow folded
 * only `isPremium`, `isCloseFriend`,
 * `restrictsNewChats` and `isSupport` from user
 * objects into direct chats, so the chat list
 * gave Joe no way to tell a mutual contact from
 * a stranger or a one-way contact. Only the
 * true case renders; others stay silent.
 * Display only; rendering it never marks
 * anything read.
 */
object MutualContactLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(isMutualContact: Boolean): UiText? = if (isMutualContact) UiText.resource(R.string.label_mutual_contact_mutual_contact) else null

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(isMutualContact: Boolean): UiText? = if (isMutualContact) UiText.resource(R.string.label_mutual_contact_mutual_contact_2) else null
}
