package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a supergroup whose
 * Star revenue statistics the user can
 * view (377). TdApi.SupergroupFullInfo
 * .canGetStarRevenueStatistics was
 * dropped everywhere: the FullInfo
 * update only extracted counts and a
 * few flags, so a group where the user
 * has Star revenue statistics access
 * looked exactly like one where they
 * do not, and a flip-phone user had no
 * cue the option exists. Positive-only
 * -- no access or unknown renders
 * nothing, so no chat is falsely
 * marked. Display only; rendering it
 * never marks anything read or opens
 * the Star revenue statistics.
 */
object StarRevenueStatisticsLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(canGetStarRevenueStatistics: Boolean): UiText? =
        if (canGetStarRevenueStatistics) {
            UiText.resource(R.string.label_star_revenue_statistics_can_view_star_revenue_statistics)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when no access. */
    fun contentDescription(canGetStarRevenueStatistics: Boolean): UiText? =
        if (canGetStarRevenueStatistics) {
            UiText.resource(R.string.label_star_revenue_statistics_you_can_view_star_revenue)
        } else {
            null
        }
}
