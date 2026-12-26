package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a bot that may set a
 * custom verification description (slice
 * 511). TDLib carries it on
 * `TdApi.BotInfo.verificationParameters`
 * (`canSetCustomDescription`); slice 437
 * folded only the parameters' presence
 * (the bot can verify accounts), so a bot
 * allowed to write its own verification
 * description looked exactly like one
 * stuck with the default, and a flip-phone
 * user had no cue before opening the chat.
 * Positive-only: false is unknown, not a
 * bot, or not allowed and renders nothing.
 * The organization name, icon, and
 * description text are never stored or
 * shown. Display only; rendering it never
 * marks anything read.
 */
object BotVerifyDescriptionLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(canSetDescription: Boolean): UiText? =
        if (canSetDescription) {
            UiText.resource(R.string.label_bot_verify_description_bot_can_set_verification_description)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when not allowed. */
    fun contentDescription(canSetDescription: Boolean): UiText? =
        if (canSetDescription) {
            UiText.resource(R.string.label_bot_verify_description_bot_can_set_verification_description_2)
        } else {
            null
        }
}
