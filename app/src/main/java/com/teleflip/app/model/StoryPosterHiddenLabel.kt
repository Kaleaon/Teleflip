package com.teleflip.app.model

import com.teleflip.app.R
import org.drinkless.tdlib.TdApi

/**
 * Display label for a chat whose
 * story posters are hidden
 * (slice 407).
 * TdApi.ChatNotificationSettings
 * .showStoryPoster was only
 * copied around inside the mute
 * flow, so a chat where story
 * posters no longer show looked
 * exactly like one where they
 * do. Stored positive-only as
 * storyPosterHidden (only when
 * the chat does not use the
 * default), so unknown or
 * posters still showing renders
 * nothing and no chat is falsely
 * marked.
 * Display only; rendering it
 * never marks anything read and
 * never changes notification
 * settings.
 */
object StoryPosterHiddenLabel {
    /** True only when story posters are hidden by chat choice, not default. */
    fun isHidden(s: TdApi.ChatNotificationSettings?): Boolean = s != null && !s.useDefaultShowStoryPoster && !s.showStoryPoster

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(storyPosterHidden: Boolean): UiText? =
        if (storyPosterHidden) {
            UiText.resource(R.string.label_story_poster_hidden_story_poster_hidden)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(storyPosterHidden: Boolean): UiText? =
        if (storyPosterHidden) {
            UiText.resource(R.string.label_story_poster_hidden_story_posters_are_hidden)
        } else {
            null
        }
}
