package com.teleflip.app.model

import com.teleflip.app.R
import org.drinkless.tdlib.TdApi

/**
 * Display label for a chat whose
 * story notifications are muted
 * (slice 404).
 * TdApi.ChatNotificationSettings
 * .muteStories was only copied
 * around inside the mute flow,
 * so a chat where stories no
 * longer alert looked exactly
 * like one where they do. Stored
 * positive-only as storiesMuted
 * (only when the chat does not
 * use the default), so unknown
 * or stories still alerting
 * renders nothing and no chat is
 * falsely marked.
 * Display only; rendering it
 * never marks anything read and
 * never changes notification
 * settings.
 */
object MutedStoriesLabel {
    /** True only when stories are muted by chat choice, not default. */
    fun isMuted(s: TdApi.ChatNotificationSettings?): Boolean = s != null && !s.useDefaultMuteStories && s.muteStories

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(storiesMuted: Boolean): UiText? = if (storiesMuted) UiText.resource(R.string.label_muted_stories_stories_muted) else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(storiesMuted: Boolean): UiText? =
        if (storiesMuted) {
            UiText.resource(R.string.label_muted_stories_story_notifications_are_muted)
        } else {
            null
        }
}
