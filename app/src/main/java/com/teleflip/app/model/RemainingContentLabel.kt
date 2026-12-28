// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

import com.teleflip.app.R

object RemainingContentLabel {
    fun pollOptionLabel(
        added: Boolean,
        optionText: String,
    ): UiText {
        val action = UiText.resource(if (added) R.string.label_rc_poll_opt_added else R.string.label_rc_poll_opt_removed)
        val option = optionText.trim()
        return if (option.isEmpty()) {
            UiText.resource(R.string.label_rc_poll_opt, action)
        } else {
            UiText.resource(R.string.label_rc_poll_opt_text, action, option)
        }
    }

    fun paidMessagePriceLabel(starCount: Long): UiText =
        if (starCount > 0) {
            UiText.plural(
                R.plurals.label_rc_paid_msg_price,
                starCount.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                starCount,
            )
        } else {
            UiText.resource(R.string.label_rc_paid_msg_price_changed)
        }

    fun directMessagePriceLabel(
        isEnabled: Boolean,
        starCount: Long,
    ): UiText =
        when {
            !isEnabled -> UiText.resource(R.string.label_rc_dm_price_off)
            starCount > 0 ->
                UiText.plural(
                    R.plurals.label_rc_dm_price_stars,
                    starCount.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                    starCount,
                )
            else -> UiText.resource(R.string.label_rc_dm_price_on)
        }

    fun paidMessagesRefundedLabel(
        messageCount: Int,
        starCount: Long,
    ): UiText {
        val messages =
            if (messageCount > 0) {
                UiText.plural(R.plurals.label_rc_paid_msgs_count, messageCount, messageCount)
            } else {
                UiText.resource(R.string.label_rc_paid_msgs_default)
            }
        return if (starCount > 0) {
            val stars =
                UiText.plural(
                    R.plurals.label_rc_stars_count,
                    starCount.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                    starCount,
                )
            UiText.resource(R.string.label_rc_paid_msgs_refunded_stars, messages, stars)
        } else {
            UiText.resource(R.string.label_rc_paid_msgs_refunded, messages)
        }
    }

    fun paymentRefundedLabel(amountText: String): UiText {
        val amount = amountText.trim()
        return if (amount.isEmpty()) {
            UiText.resource(R.string.label_rc_payment_refunded)
        } else {
            UiText.resource(R.string.label_rc_payment_refunded_amt, amount)
        }
    }

    fun giftLabel(
        emoji: String,
        starCount: Long,
        noteText: String,
    ): UiText {
        val parts = mutableListOf<UiText>(UiText.resource(R.string.label_rc_gift_word))
        if (emoji.isNotBlank()) parts += UiText.of(emoji.trim())
        if (starCount > 0) {
            parts +=
                UiText.plural(
                    R.plurals.label_rc_stars_count,
                    starCount.coerceAtMost(Int.MAX_VALUE.toLong()).toInt(),
                    starCount,
                )
        }
        val header =
            UiText.resource(
                R.string.label_rc_gift_header,
                UiText.joined(parts, UiText.resource(R.string.label_bullet_separator)),
            )
        val note = noteText.trim()
        return if (note.isEmpty()) header else UiText.resource(R.string.label_rc_with_note, header, note)
    }

    fun upgradedGiftLabel(
        title: String,
        number: Int,
        noteText: String,
    ): UiText {
        val name =
            title.trim().takeIf { it.isNotEmpty() }?.let { UiText.of(it) }
                ?: UiText.resource(R.string.label_rc_upgraded_gift_default)
        val header =
            if (number > 0) {
                UiText.resource(R.string.label_rc_upgraded_gift_num, name, number)
            } else {
                UiText.resource(R.string.label_rc_gift_header, name)
            }
        val note = noteText.trim()
        return if (note.isEmpty()) header else UiText.resource(R.string.label_rc_with_note, header, note)
    }

    fun giftOfferLabel(
        title: String,
        rejected: Boolean,
        wasExpired: Boolean,
    ): UiText {
        val name = title.trim()
        val what =
            UiText.resource(
                when {
                    rejected && wasExpired -> R.string.label_rc_gift_offer_expired
                    rejected -> R.string.label_rc_gift_offer_rejected
                    else -> R.string.label_rc_gift_offer
                },
            )
        return if (name.isEmpty()) {
            UiText.resource(R.string.label_rc_gift_header, what)
        } else {
            UiText.resource(R.string.label_rc_gift_offer_named, what, name)
        }
    }

    fun suggestedPostDeclinedLabel(comment: String): UiText {
        val note = comment.trim()
        return if (note.isEmpty()) {
            UiText.resource(R.string.label_rc_suggested_post_declined)
        } else {
            UiText.resource(R.string.label_rc_suggested_post_declined_note, note)
        }
    }

    fun tonConnectLabel(dappName: String): UiText {
        val name = dappName.trim()
        return if (name.isEmpty()) {
            UiText.resource(R.string.label_rc_ton_connect)
        } else {
            UiText.resource(R.string.label_rc_ton_connect_named, name)
        }
    }
}
