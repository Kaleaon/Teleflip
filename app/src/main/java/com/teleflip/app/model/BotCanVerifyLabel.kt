package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a bot that can
 * verify other accounts (slice 437).
 * TdApi.UserFullInfo.botInfo
 * .verificationParameters was dropped
 * everywhere: BotInfo was only read for
 * its privacy-policy URL, manager
 * marker, media previews, emoji-status
 * capability, menu button and affiliate
 * program (slices 427-428, 433-436), so
 * a bot able to grant verification to
 * other accounts looked exactly like an
 * ordinary bot -- distinct from a bot
 * that is itself verified, already shown
 * via botVerified. On a keypad phone
 * there is no bot profile page to glance
 * at before opening it, so the chat
 * list/profile carries the marker.
 * Presence only -- organization name,
 * icon and description parameters are
 * never stored, shown, or fetched.
 * Positive-only -- unknown, not a bot,
 * or no verification parameters renders
 * nothing. Display only; rendering it
 * never marks anything read and never
 * verifies any account.
 */
object BotCanVerifyLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(botCanVerifyAccounts: Boolean): UiText? =
        if (botCanVerifyAccounts) {
            UiText.resource(R.string.label_bot_can_verify_bot_can_verify_accounts)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(botCanVerifyAccounts: Boolean): UiText? =
        if (botCanVerifyAccounts) {
            UiText.resource(R.string.label_bot_can_verify_bot_can_verify_accounts_2)
        } else {
            null
        }
}
