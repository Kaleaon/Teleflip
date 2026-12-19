package com.teleflip.app.model

/**
 * Display label for a direct-chat
 * partner who has sponsored messages
 * enabled (slice 383). TdApi
 * .UserFullInfo
 * .hasSponsoredMessagesEnabled was
 * dropped everywhere: the FullInfo
 * update only extracted a few flags,
 * so a partner with sponsored
 * messages on looked exactly like one
 * with them off, and a flip-phone
 * user had no cue. Distinct from
 * canHaveSponsoredMessages, which is
 * about channels showing sponsored
 * posts. Positive-only -- off or
 * unknown renders nothing, so no chat
 * is falsely marked. Display only;
 * rendering it never marks anything
 * read or changes the setting.
 */
object SponsoredMessagesEnabledLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(sponsoredMessagesEnabled: Boolean): String? = if (sponsoredMessagesEnabled) " · sponsored messages on" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(sponsoredMessagesEnabled: Boolean): String? = if (sponsoredMessagesEnabled) "sponsored messages enabled" else null
}
