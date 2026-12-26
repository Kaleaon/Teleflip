package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a direct chat whose user
 * restricts new chats from non-contacts.
 * `TdApi.User.restrictsNewChats` was not read
 * anywhere: UserCacheFlow folded only `isPremium`
 * and `isCloseFriend` from user objects into
 * direct chats, so the chat list gave Joe no
 * warning before opening or messaging someone
 * whose new-chat restriction may block or limit
 * the conversation. Only the true case renders;
 * everyone else stays silent. Display only;
 * rendering it never marks anything read.
 */
object RestrictsNewChatsLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(restrictsNewChats: Boolean): UiText? =
        if (restrictsNewChats) {
            UiText.resource(R.string.label_restricts_new_chats_restricts_new_chats)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(restrictsNewChats: Boolean): UiText? =
        if (restrictsNewChats) {
            UiText.resource(R.string.label_restricts_new_chats_restricts_new_chats_2)
        } else {
            null
        }
}
