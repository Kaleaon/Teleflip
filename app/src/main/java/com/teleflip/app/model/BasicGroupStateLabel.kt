package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a basic group that is no
 * longer the live group. `TdApi.BasicGroup`
 * .isActive and .upgradedToSupergroupId
 * (slice 350) were dropped, so an upgraded or
 * inactive basic group looked like an ordinary
 * group in the chat list and a keypad user got
 * no hint to use the supergroup instead. The
 * model stores a code (0 active, unknown or
 * not a basic group, 1 inactive, 2 upgraded
 * to a supergroup; upgraded wins, as the more
 * specific state); other codes render
 * nothing. Display only; rendering it never
 * marks anything read.
 */
object BasicGroupStateLabel {
    /** Model code for a basic group's state. */
    fun stateOf(
        isActive: Boolean,
        upgradedToSupergroupId: Long,
    ): Int =
        when {
            upgradedToSupergroupId != 0L -> 2
            !isActive -> 1
            else -> 0
        }

    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(basicGroupState: Int): UiText? =
        when (basicGroupState) {
            1 -> UiText.resource(R.string.label_basic_group_state_inactive_group)
            2 -> UiText.resource(R.string.label_basic_group_state_upgraded_to_supergroup)
            else -> null
        }

    /** Spoken form for accessibility, or null when active. */
    fun contentDescription(basicGroupState: Int): UiText? =
        when (basicGroupState) {
            1 -> UiText.resource(R.string.label_basic_group_state_inactive_group_2)
            2 -> UiText.resource(R.string.label_basic_group_state_group_upgraded_to_a_supergroup)
            else -> null
        }
}
