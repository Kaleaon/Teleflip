package com.teleflip.app.model

/**
 * Display label for a chat that charges
 * Telegram Stars per sent message.
 * `TdApi.Supergroup.paidMessageStarCount` was
 * not read anywhere at chat level, so a keypad
 * user got no cost warning before opening (and
 * sending in) a paid-messages group; slice 337
 * folds the direct-chat twin,
 * `TdApi.User.paidMessageStarCount`, into the
 * same chat field. Slice 464 adds the
 * reverse direction,
 * `TdApi.UserFullInfo
 * .incomingPaidMessageStarCount`: Stars
 * the partner must pay per message sent
 * to the current user, dropped everywhere
 * before. Zero or negative counts render
 * nothing. Display only; rendering it
 * never marks anything read and never
 * pays anything.
 */
object PaidMessagesLabel {
    /** Meta-line suffix after the chat-list time, or null. */
    fun metaSuffix(paidMessageStarCount: Long): String? =
        when {
            paidMessageStarCount == 1L -> " · 1 star/message"
            paidMessageStarCount > 1L ->
                " · $paidMessageStarCount stars/message"
            else -> null
        }

    /** Spoken form for accessibility, or null when free. */
    fun contentDescription(paidMessageStarCount: Long): String? =
        when {
            paidMessageStarCount == 1L ->
                "sending a message here costs 1 Telegram Star"
            paidMessageStarCount > 1L ->
                "sending a message here costs " +
                    "$paidMessageStarCount Telegram Stars"
            else -> null
        }

    /** Meta suffix for Stars the partner pays to reach us, or null. */
    fun incomingMetaSuffix(incomingPaidMessageStarCount: Long): String? =
        when {
            incomingPaidMessageStarCount == 1L -> " · pays 1 star/message to reach you"
            incomingPaidMessageStarCount > 1L ->
                " · pays $incomingPaidMessageStarCount stars/message to reach you"
            else -> null
        }

    /** Spoken form for the incoming price, or null when free. */
    fun incomingContentDescription(incomingPaidMessageStarCount: Long): String? =
        when {
            incomingPaidMessageStarCount == 1L ->
                "this person pays 1 Telegram Star per message sent to you"
            incomingPaidMessageStarCount > 1L ->
                "this person pays $incomingPaidMessageStarCount Telegram Stars " +
                    "per message sent to you"
            else -> null
        }
}
