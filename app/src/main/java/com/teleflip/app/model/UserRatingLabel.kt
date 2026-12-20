package com.teleflip.app.model

/**
 * Display label for a direct-chat
 * partner's Telegram rating level
 * (slice 400), including whether
 * that level is the maximum
 * (slice 429).
 * TdApi.UserFullInfo.rating was
 * dropped everywhere: the FullInfo
 * fold only extracted a few flags,
 * so a rated partner looked exactly
 * like an unrated one, and a partner
 * at the maximum level looked like
 * one who could still climb. Stored
 * positive-only as userRatingLevel
 * and ratingAtMaximumLevel, so
 * unknown or unrated renders
 * nothing and nobody is falsely
 * marked. The rating score itself
 * is never stored.
 * Display only; rendering it
 * never marks anything read.
 */
object UserRatingLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(
        userRatingLevel: Int,
        ratingAtMaximumLevel: Boolean,
    ): String? =
        when {
            userRatingLevel <= 0 -> null
            ratingAtMaximumLevel -> " · rating level $userRatingLevel (maximum)"
            else -> " · rating level $userRatingLevel"
        }

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(
        userRatingLevel: Int,
        ratingAtMaximumLevel: Boolean,
    ): String? =
        when {
            userRatingLevel <= 0 -> null
            ratingAtMaximumLevel -> "Telegram rating level $userRatingLevel, maximum level reached"
            else -> "Telegram rating level $userRatingLevel"
        }
}
