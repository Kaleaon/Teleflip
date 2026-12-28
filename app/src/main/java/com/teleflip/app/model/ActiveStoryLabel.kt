package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a chat's active-story state.
 * `TdApi.Supergroup.activeStoryState` was not read
 * anywhere and `UpdateChatActiveStories` was not
 * dispatched, so the chat list gave Joe no hint a
 * group/channel had a story waiting (or a live
 * story running); the direct-chat half
 * (`TdApi.User.activeStoryState`, slice 346) folds
 * in via UserCacheFlow so a person's story shows
 * from the first user object too. State is
 * live-only, never
 * persisted: a stored unread flag would go stale
 * once the story is read or expires. Only unread
 * and live render; none/read stay silent.
 * Display only; rendering it never marks a story
 * or message read.
 */
object ActiveStoryLabel {
    const val NONE = 0
    const val UNREAD = 1
    const val READ = 2
    const val LIVE = 3

    /** State from a TdApi.ActiveStoryState subtype. */
    fun stateOf(
        isUnread: Boolean,
        isRead: Boolean,
        isLive: Boolean,
    ): Int =
        when {
            isLive -> LIVE
            isUnread -> UNREAD
            isRead -> READ
            else -> NONE
        }

    /** State derived from an UpdateChatActiveStories payload. */
    fun stateOfStories(
        hasStories: Boolean,
        hasUnread: Boolean,
        hasLive: Boolean,
    ): Int =
        when {
            hasLive -> LIVE
            hasUnread -> UNREAD
            hasStories -> READ
            else -> NONE
        }

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(activeStoryState: Int): UiText? =
        when (activeStoryState) {
            UNREAD -> UiText.resource(R.string.label_active_story_active_story)
            LIVE -> UiText.resource(R.string.label_active_story_live_story)
            else -> null
        }

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(activeStoryState: Int): UiText? =
        when (activeStoryState) {
            UNREAD -> UiText.resource(R.string.label_active_story_unread_active_story)
            LIVE -> UiText.resource(R.string.label_active_story_live_story_2)
            else -> null
        }
}
