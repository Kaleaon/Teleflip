package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a basic group the user
 * created (slice 493). TdApi.BasicGroupFullInfo
 * .creatorUserId was dropped everywhere: the
 * hide-members and anti-spam rights (slice 471)
 * and the bot-command and invite-link markers
 * were folded in, but never who created the
 * group, so a group the user started looked
 * exactly like one someone else started and
 * added them to. The creator id is matched
 * against the user's own id at fold time and
 * never stored or shown. Positive-only --
 * unknown, not a basic group, or created by
 * someone else renders nothing, so no group is
 * falsely claimed. Display only; rendering it
 * never marks anything read and never changes
 * a setting.
 */
object BasicGroupCreatorLabel {
    /** True only when the creator is the user. */
    fun isCreator(
        creatorUserId: Long,
        currentUserId: Long?,
    ): Boolean = creatorUserId != 0L && currentUserId != null && creatorUserId == currentUserId

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(createdByYou: Boolean): UiText? = if (createdByYou) UiText.resource(R.string.label_basic_group_creator_created_by_you) else null

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(createdByYou: Boolean): UiText? = if (createdByYou) UiText.resource(R.string.label_basic_group_creator_created_by_you_2) else null
}
