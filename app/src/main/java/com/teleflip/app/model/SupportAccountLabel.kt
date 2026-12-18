package com.teleflip.app.model

/**
 * Display label for a direct chat whose user is
 * an official Telegram support account.
 * `TdApi.User.isSupport` was not read anywhere:
 * UserCacheFlow folded only `isPremium`,
 * `isCloseFriend` and `restrictsNewChats` from
 * user objects into direct chats, so the chat
 * list gave Joe no way to tell real Telegram
 * support from an impostor account claiming to
 * be support. Only the true case renders;
 * ordinary users stay silent. Display only;
 * rendering it never marks anything read.
 */
object SupportAccountLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(isSupport: Boolean): String? = if (isSupport) " · support account" else null

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(isSupport: Boolean): String? = if (isSupport) "support account" else null
}
