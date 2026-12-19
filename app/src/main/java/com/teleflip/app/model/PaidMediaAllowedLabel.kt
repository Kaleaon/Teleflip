package com.teleflip.app.model

/**
 * Display label for a supergroup/channel
 * where paid media posts are allowed
 * (slice 367). TdApi.SupergroupFullInfo
 * .hasPaidMediaAllowed was dropped
 * everywhere: the FullInfo update only
 * extracted counts and a few flags, so a
 * channel that allows paid photos/videos
 * looked exactly like one that does not,
 * and a flip-phone user had no cue that
 * some media may sit behind a Stars
 * paywall. Positive-only -- false is
 * unknown or not allowed and renders
 * nothing, so no chat is falsely marked
 * as carrying paid media. Display only;
 * rendering it never marks anything read
 * and never buys or opens paid media.
 */
object PaidMediaAllowedLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasPaidMediaAllowed: Boolean): String? = if (hasPaidMediaAllowed) " · paid media allowed" else null

    /** Spoken form for accessibility, or null when not allowed. */
    fun contentDescription(hasPaidMediaAllowed: Boolean): String? = if (hasPaidMediaAllowed) "paid media allowed" else null
}
