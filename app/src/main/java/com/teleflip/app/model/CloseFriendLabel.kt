package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a direct chat whose user is
 * marked a close friend. `TdApi.User.isCloseFriend`
 * was not read anywhere: UserCacheFlow folded only
 * `isPremium` from user objects into direct chats,
 * so the chat list gave Joe no hint which private
 * chats are his close friends (the list Telegram
 * uses for close-friends stories). Only the true
 * case renders; everyone else stays silent.
 * Display only; rendering it never marks a story
 * or message read.
 */
object CloseFriendLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(isCloseFriend: Boolean): UiText? = if (isCloseFriend) UiText.resource(R.string.label_close_friend_close_friend) else null

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(isCloseFriend: Boolean): UiText? = if (isCloseFriend) UiText.resource(R.string.label_close_friend_close_friend_2) else null
}
