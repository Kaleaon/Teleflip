package com.teleflip.app.model

/**
 * Display label for a supergroup with pinned
 * profile stories (slice 357).
 * TdApi.SupergroupFullInfo.hasPinnedStories
 * was dropped everywhere:
 * UpdateSupergroupFullInfo only extracted
 * slow-mode, paid-message stars, hidden
 * members and aggressive anti-spam, so a
 * group/channel whose profile carries pinned
 * stories -- permanent content, unlike the
 * 24-hour active stories ActiveStoryLabel
 * already marks -- looked exactly like one
 * with none, and a flip-phone user had no
 * cue the pinned stories exist at all.
 * Positive-only -- no pinned stories is the
 * common case and renders nothing. Display
 * only; rendering it never marks a story or
 * message read.
 */
object PinnedStoriesLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasPinnedStories: Boolean): String? = if (hasPinnedStories) " · pinned stories" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasPinnedStories: Boolean): String? = if (hasPinnedStories) "has pinned stories" else null
}
