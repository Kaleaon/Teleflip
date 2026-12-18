package com.teleflip.app.model

/**
 * Display label for a supergroup enforcing
 * slow mode.
 * `TdApi.Supergroup.isSlowModeEnabled` was not
 * read anywhere, so a keypad user had no hint
 * before opening that sending is rate-limited
 * there. Display only; rendering it never
 * marks anything read.
 */
object SlowModeLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(isSlowModeEnabled: Boolean): String? = if (isSlowModeEnabled) " \u00b7 slow mode" else null

    /** Spoken form for accessibility, or null when off. */
    fun contentDescription(isSlowModeEnabled: Boolean): String? = if (isSlowModeEnabled) "slow mode on" else null
}
