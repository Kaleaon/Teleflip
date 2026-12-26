package com.teleflip.app.model

import com.teleflip.app.R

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
    fun metaSuffix(isSlowModeEnabled: Boolean): UiText? = if (isSlowModeEnabled) UiText.resource(R.string.label_slow_mode_slow_mode) else null

    /** Spoken form for accessibility, or null when off. */
    fun contentDescription(isSlowModeEnabled: Boolean): UiText? = if (isSlowModeEnabled) UiText.resource(R.string.label_slow_mode_slow_mode_on) else null
}
