package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a supergroup whose
 * revenue statistics the user can view
 * (376). TdApi.SupergroupFullInfo
 * .canGetRevenueStatistics was dropped
 * everywhere: the FullInfo update only
 * extracted counts and a few flags, so
 * a group where the user has revenue
 * statistics access looked exactly
 * like one where they do not, and a
 * flip-phone user had no cue the
 * option exists. Positive-only -- no
 * access or unknown renders nothing,
 * so no chat is falsely marked.
 * Display only; rendering it never
 * marks anything read or opens the
 * revenue statistics.
 */
object RevenueStatisticsLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(canGetRevenueStatistics: Boolean): UiText? =
        if (canGetRevenueStatistics) {
            UiText.resource(R.string.label_revenue_statistics_can_view_revenue_statistics)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when no access. */
    fun contentDescription(canGetRevenueStatistics: Boolean): UiText? =
        if (canGetRevenueStatistics) {
            UiText.resource(R.string.label_revenue_statistics_you_can_view_revenue_statistics)
        } else {
            null
        }
}
