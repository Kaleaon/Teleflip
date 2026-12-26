package com.teleflip.app.model

import com.teleflip.app.R

/**
 * Display label for a bot with an
 * affiliate program (slice 436).
 * TdApi.UserFullInfo.botInfo
 * .affiliateProgram was dropped
 * everywhere: BotInfo was only read for
 * its privacy-policy URL, manager
 * marker, media previews, emoji-status
 * capability and menu button (slices
 * 427-428, 433-435), so a bot running an
 * affiliate program (promoters earn a
 * share for bringing in users) looked
 * exactly like one without. On a keypad
 * phone there is no bot profile page to
 * glance at before opening it, so the
 * chat list/profile carries the marker.
 * Presence only -- program terms, rates
 * and IDs are never stored, shown, or
 * fetched. Positive-only -- unknown, not
 * a bot, or no affiliate program renders
 * nothing. Display only; rendering it
 * never marks anything read and never
 * joins or promotes the program.
 */
object BotAffiliateProgramLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(botHasAffiliateProgram: Boolean): UiText? =
        if (botHasAffiliateProgram) {
            UiText.resource(R.string.label_bot_affiliate_program_bot_has_affiliate_program)
        } else {
            null
        }

    /** Spoken form for accessibility, or null when silent. */
    fun contentDescription(botHasAffiliateProgram: Boolean): UiText? =
        if (botHasAffiliateProgram) {
            UiText.resource(R.string.label_bot_affiliate_program_bot_has_affiliate_program_2)
        } else {
            null
        }
}
