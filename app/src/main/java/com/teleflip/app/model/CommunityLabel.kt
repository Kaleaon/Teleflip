package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a chat that belongs
 * to a community (slice 369).
 * TdApi.SupergroupFullInfo.communityId
 * was dropped everywhere: the FullInfo
 * update only extracted counts and a few
 * flags, so a group that is part of a
 * larger community looked exactly like a
 * standalone one, and a flip-phone user
 * had no cue related chats exist under
 * the same community. Slice 472 folds
 * TdApi.UserFullInfo.communityId too, so
 * a private chat with a person in a
 * community shows the same cue instead
 * of looking standalone. Positive-only --
 * no community known renders nothing, so
 * no chat is falsely marked grouped.
 * Display only; rendering it never marks
 * anything read and never opens it.
 */
object CommunityLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(isInCommunity: Boolean): UiText? = if (isInCommunity) UiText.resource(R.string.label_community_in_community) else null

    /** Spoken form for accessibility, or null when standalone. */
    fun contentDescription(isInCommunity: Boolean): UiText? = if (isInCommunity) UiText.resource(R.string.label_community_in_community_2) else null
}
