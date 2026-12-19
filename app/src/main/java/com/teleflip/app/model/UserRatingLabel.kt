package com.teleflip.app.model

/**
 * Display label for a direct-chat
 * partner's Telegram rating level
 * (slice 400).
 * TdApi.UserFullInfo.rating was
 * dropped everywhere: the FullInfo
 * fold only extracted a few flags,
 * so a rated partner looked exactly
 * like an unrated one. Stored
 * positive-only as userRatingLevel,
 * so unknown or unrated renders
 * nothing and nobody is falsely
 * marked. The rating score itself
 * is never stored.
 * Display only; rendering it
 * never marks anything read.
 */
object UserRatingLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(userRatingLevel: Int): String? = if (userRatingLevel > 0) " · rating level $userRatingLevel" else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(userRatingLevel: Int): String? = if (userRatingLevel > 0) "Telegram rating level $userRatingLevel" else null
}
