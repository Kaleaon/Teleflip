package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a direct-chat partner who
 * has posted stories to their profile
 * (slice 360).
 * TdApi.UserFullInfo.hasPostedToProfileStories
 * was dropped everywhere: UpdateUserFullInfo
 * only extracted paid-message stars, unofficial
 * app, groups in common and gift count, so a
 * partner whose profile carries posted stories
 * -- permanent content, unlike the 24-hour
 * active stories ActiveStoryLabel already
 * marks -- looked exactly like one with none,
 * and a flip-phone user had no cue the profile
 * stories exist at all. Positive-only -- no
 * profile stories is the common case and
 * renders nothing. Display only; rendering it
 * never marks a story or message read.
 */
object ProfileStoriesLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(hasPostedToProfileStories: Boolean): UiText? =
        if (hasPostedToProfileStories) {
            UiText.resource(R.string.label_profile_stories_profile_stories)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(hasPostedToProfileStories: Boolean): UiText? =
        if (hasPostedToProfileStories) {
            UiText.resource(R.string.label_profile_stories_has_profile_stories)
        } else {
            null
        }
}
