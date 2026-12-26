package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a supergroup whose
 * statistics the user can view (375).
 * TdApi.SupergroupFullInfo
 * .canGetStatistics was dropped
 * everywhere: the FullInfo update only
 * extracted counts and a few flags, so
 * a group where the user has statistics
 * access looked exactly like one where
 * they do not, and a flip-phone user
 * had no cue the option exists.
 * Positive-only -- no access or unknown
 * renders nothing, so no chat is falsely
 * marked. Display only; rendering it
 * never marks anything read or opens
 * the statistics.
 */
object StatisticsAccessLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(canGetStatistics: Boolean): UiText? = if (canGetStatistics) UiText.resource(R.string.label_statistics_access_can_view_statistics) else null

    /** Spoken form for accessibility, or null when no access. */
    fun contentDescription(canGetStatistics: Boolean): UiText? =
        if (canGetStatistics) {
            UiText.resource(R.string.label_statistics_access_you_can_view_statistics)
        } else {
            null
        }
}
