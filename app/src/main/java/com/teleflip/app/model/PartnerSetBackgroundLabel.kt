package com.teleflip.app.model

/**
 * Display label for a direct chat whose
 * partner set a custom chat background
 * for both sides (379). TdApi
 * .UserFullInfo.setChatBackground was
 * dropped everywhere: the FullInfo
 * update only extracted a few flags, so
 * a partner who set the background
 * looked exactly like one who did not,
 * and a flip-phone user had no cue why
 * the chat background changed.
 * Positive-only -- not set or unknown
 * renders nothing, so no chat is
 * falsely marked. Display only;
 * rendering it never marks anything
 * read or changes the background.
 */
object PartnerSetBackgroundLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(setChatBackground: Boolean): String? = if (setChatBackground) " · set chat background" else null

    /** Spoken form for accessibility, or null when not set. */
    fun contentDescription(setChatBackground: Boolean): String? = if (setChatBackground) "they set the chat background" else null
}
