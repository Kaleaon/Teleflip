package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a direct-chat partner using
 * an unofficial Telegram app (slice 355).
 * TdApi.UserFullInfo.usesUnofficialApp was
 * dropped everywhere: UpdateUserFullInfo only
 * extracted outgoing paid-message stars, so a
 * contact on an unofficial client -- which
 * Telegram flags as potentially unsafe for the
 * account and its chats -- looked exactly like
 * one on an official app. Positive-only --
 * official apps are the common case and render
 * nothing. Display only; rendering it never
 * marks anything read.
 */
object UnofficialAppLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(usesUnofficialApp: Boolean): UiText? = if (usesUnofficialApp) UiText.resource(R.string.label_unofficial_app_unofficial_app) else null

    /** Spoken form for accessibility, or null when ordinary. */
    fun contentDescription(usesUnofficialApp: Boolean): UiText? =
        if (usesUnofficialApp) {
            UiText.resource(R.string.label_unofficial_app_uses_an_unofficial_app)
        } else {
            null
        }
}
