package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a chat verified by a
 * bot (slice 382). TdApi.UserFullInfo
 * .botVerification and TdApi
 * .SupergroupFullInfo.botVerification
 * were dropped everywhere: the FullInfo
 * updates only extracted a few flags, so
 * a bot-verified direct chat or
 * group/channel looked exactly like an
 * unverified one, and a flip-phone user
 * had no cue the verification exists.
 * Distinct from official verification
 * (isVerified). Positive-only -- none or
 * unknown renders nothing, so no chat is
 * falsely marked. Display only;
 * rendering it never marks anything read
 * or contacts the verifying bot.
 */
object BotVerificationLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(botVerified: Boolean): UiText? = if (botVerified) UiText.resource(R.string.label_bot_verification_bot_verified) else null

    /** Spoken form for accessibility, or null when none. */
    fun contentDescription(botVerified: Boolean): UiText? = if (botVerified) UiText.resource(R.string.label_bot_verification_verified_by_a_bot) else null
}
