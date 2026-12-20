package com.teleflip.app.model

/**
 * Display label for a direct-chat
 * partner's Telegram rating level
 * (slice 400), including whether
 * that level is the maximum
 * (slice 429) and any pending
 * rating level (slice 430).
 * TdApi.UserFullInfo.rating and
 * .pendingRating were dropped
 * everywhere: the FullInfo fold
 * only extracted a few flags, so
 * a rated partner looked exactly
 * like an unrated one, a partner
 * at the maximum level looked like
 * one who could still climb, and
 * a pending level change was
 * invisible. Stored positive-only
 * as userRatingLevel,
 * ratingAtMaximumLevel and
 * pendingRatingLevel, so unknown
 * or unrated renders nothing and
 * nobody is falsely marked. A
 * pending level equal to the
 * current level (or none) stays
 * silent. The rating scores and
 * pending date are never stored.
 * Display only; rendering it
 * never marks anything read.
 */
object UserRatingLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(
        userRatingLevel: Int,
        ratingAtMaximumLevel: Boolean,
        pendingRatingLevel: Int,
    ): String? {
        val pending = pendingLevel(userRatingLevel, pendingRatingLevel)
        return when {
            userRatingLevel <= 0 -> pending?.let { " · rating level $it pending" }
            ratingAtMaximumLevel -> " · rating level $userRatingLevel (maximum)" + pendingText(pending)
            else -> " · rating level $userRatingLevel" + pendingText(pending)
        }
    }

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(
        userRatingLevel: Int,
        ratingAtMaximumLevel: Boolean,
        pendingRatingLevel: Int,
    ): String? {
        val pending = pendingLevel(userRatingLevel, pendingRatingLevel)
        return when {
            userRatingLevel <= 0 -> pending?.let { "Telegram rating level $it pending" }
            ratingAtMaximumLevel -> "Telegram rating level $userRatingLevel, maximum level reached" + pendingText(pending)
            else -> "Telegram rating level $userRatingLevel" + pendingText(pending)
        }
    }

    private fun pendingLevel(
        userRatingLevel: Int,
        pendingRatingLevel: Int,
    ): Int? = pendingRatingLevel.takeIf { it > 0 && it != userRatingLevel }

    private fun pendingText(pending: Int?): String = pending?.let { ", level $it pending" } ?: ""
}
