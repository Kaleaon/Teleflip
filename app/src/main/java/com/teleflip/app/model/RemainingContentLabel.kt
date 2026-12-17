// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

/*
 * Labels for the last TDLib contents that rendered as the bare
 * "[Message]" placeholder (parity §3.4 completion, slice 239):
 * poll-option updates, paid/direct-message price changes and
 * refunds, bot-payment refunds, gifts and gift purchase offers,
 * declined suggested posts, TON Connect requests, and widgets.
 * Slices 236/238 labelled the service and common contents; with
 * RemainingContentFlow's plain-label map this covers every
 * MessageContent subclass in the bundled TDLib. Amounts whose
 * unit scale is unverified on this client (Grams, TON wallet
 * transfers) are named in the flow, never numbered here. Pure:
 * no Android or TDLib classes, plain-JUnit testable, text only
 * so every label reads the same under D-pad focus.
 */
object RemainingContentLabel {
    /** Poll option added to / removed from a poll after sending. */
    fun pollOptionLabel(
        added: Boolean,
        optionText: String,
    ): String {
        val action = if (added) "added" else "removed"
        val option = optionText.trim()
        return if (option.isEmpty()) {
            "📊 [Poll option $action]"
        } else {
            "📊 [Poll option $action: $option]"
        }
    }

    /** Paid-message price change; 0 Stars claims no price. */
    fun paidMessagePriceLabel(starCount: Long): String =
        if (starCount > 0) {
            "⭐ [Paid-message price: $starCount Star${if (starCount == 1L) "" else "s"}]"
        } else {
            "⭐ [Paid-message price changed]"
        }

    /** Direct-message price change in a channel's DM chat. */
    fun directMessagePriceLabel(
        isEnabled: Boolean,
        starCount: Long,
    ): String =
        when {
            !isEnabled -> "⭐ [Paid direct messages turned off]"
            starCount > 0 ->
                "⭐ [Paid direct messages: $starCount Star${if (starCount == 1L) "" else "s"} each]"
            else -> "⭐ [Paid direct messages turned on]"
        }

    /** Paid messages refunded back to the sender. */
    fun paidMessagesRefundedLabel(
        messageCount: Int,
        starCount: Long,
    ): String {
        val messages =
            if (messageCount > 0) {
                "$messageCount paid message${if (messageCount == 1) "" else "s"}"
            } else {
                "Paid messages"
            }
        return if (starCount > 0) {
            "⭐ [$messages refunded: $starCount Star${if (starCount == 1L) "" else "s"}]"
        } else {
            "⭐ [$messages refunded]"
        }
    }

    /** Bot payment refunded; amount pre-formatted by the caller. */
    fun paymentRefundedLabel(amountText: String): String {
        val amount = amountText.trim()
        return if (amount.isEmpty()) "🧾 [Payment refunded]" else "🧾 [Payment refunded: $amount]"
    }

    /**
     * Regular gift message: sticker emoji and Star price when
     * TDLib reports them, plus the sender's note when present.
     */
    fun giftLabel(
        emoji: String,
        starCount: Long,
        noteText: String,
    ): String {
        val parts = mutableListOf("Gift")
        if (emoji.isNotBlank()) parts += emoji.trim()
        if (starCount > 0) parts += "$starCount Star${if (starCount == 1L) "" else "s"}"
        val header = "🎁 [${parts.joinToString(" • ")}]"
        val note = noteText.trim()
        return if (note.isEmpty()) header else "$header\n$note"
    }

    /** Upgraded (collectible) gift, named and numbered when known. */
    fun upgradedGiftLabel(
        title: String,
        number: Int,
        noteText: String,
    ): String {
        val name = title.trim().ifEmpty { "Upgraded gift" }
        val header = if (number > 0) "🎁 [$name #$number]" else "🎁 [$name]"
        val note = noteText.trim()
        return if (note.isEmpty()) header else "$header\n$note"
    }

    /** Purchase offer on an upgraded gift, or its rejection. */
    fun giftOfferLabel(
        title: String,
        rejected: Boolean,
        wasExpired: Boolean,
    ): String {
        val name = title.trim()
        val what =
            when {
                rejected && wasExpired -> "Gift purchase offer expired"
                rejected -> "Gift purchase offer rejected"
                else -> "Gift purchase offer"
            }
        return if (name.isEmpty()) "🎁 [$what]" else "🎁 [$what: $name]"
    }

    /** Suggested post declined, with the channel's comment. */
    fun suggestedPostDeclinedLabel(comment: String): String {
        val note = comment.trim()
        return if (note.isEmpty()) {
            "📝 [Suggested post declined]"
        } else {
            "📝 [Suggested post declined]\n$note"
        }
    }

    /** TON Connect request from a dapp; session data never shown. */
    fun tonConnectLabel(dappName: String): String {
        val name = dappName.trim()
        return if (name.isEmpty()) {
            "💎 [TON Connect request]"
        } else {
            "💎 [TON Connect request: $name]"
        }
    }
}
