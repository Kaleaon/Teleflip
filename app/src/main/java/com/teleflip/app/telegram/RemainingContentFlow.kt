// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import com.teleflip.app.model.InvoicePaymentPolicy
import com.teleflip.app.model.RemainingContentLabel
import com.teleflip.app.model.UiText
import org.drinkless.tdlib.TdApi

/**
 * Dispatch for the last TDLib contents that fell through
 * MessageExtractFlow.extractMessageText to "[Message]" (parity
 * §3.4 completion, slice 239). Kept out of MessageExtractFlow
 * so that class gains no new detekt LargeClass smell; wording
 * lives in RemainingContentLabel, this only supplies fields.
 * Amounts whose unit scale is unverified on this client
 * (Grams, TON wallet transfers) are named, never numbered, and
 * a wallet comment is never shown (it may be encrypted).
 * MessageGift/MessageUpgradedGift are labelled on main via
 * StarGiftPolicy, so their branches are dropped here (239r
 * rebase); RemainingContentLabel's gift wording stays tested.
 */
class RemainingContentFlow {
    fun text(content: TdApi.MessageContent): UiText? =
        when (content.constructor) {
            TdApi.MessagePollOptionAdded.CONSTRUCTOR ->
                RemainingContentLabel.pollOptionLabel(
                    added = true,
                    (content as TdApi.MessagePollOptionAdded).text?.text.orEmpty(),
                )
            TdApi.MessagePollOptionDeleted.CONSTRUCTOR ->
                RemainingContentLabel.pollOptionLabel(
                    added = false,
                    (content as TdApi.MessagePollOptionDeleted).text?.text.orEmpty(),
                )
            TdApi.MessagePaidMessagePriceChanged.CONSTRUCTOR ->
                RemainingContentLabel.paidMessagePriceLabel(
                    (content as TdApi.MessagePaidMessagePriceChanged).paidMessageStarCount,
                )
            TdApi.MessageDirectMessagePriceChanged.CONSTRUCTOR -> {
                val price = content as TdApi.MessageDirectMessagePriceChanged
                RemainingContentLabel.directMessagePriceLabel(price.isEnabled, price.paidMessageStarCount)
            }
            TdApi.MessagePaidMessagesRefunded.CONSTRUCTOR -> {
                val refund = content as TdApi.MessagePaidMessagesRefunded
                RemainingContentLabel.paidMessagesRefundedLabel(refund.messageCount, refund.starCount)
            }
            else -> text2(content)
        }

    // Split from text so neither dispatch adds a detekt
    // complexity smell (same pattern as slices 236/238).
    private fun text2(content: TdApi.MessageContent): UiText? =
        when (content.constructor) {
            TdApi.MessagePaymentRefunded.CONSTRUCTOR -> {
                val refund = content as TdApi.MessagePaymentRefunded
                RemainingContentLabel.paymentRefundedLabel(
                    InvoicePaymentPolicy.formatAmount(refund.currency, refund.totalAmount),
                )
            }
            TdApi.MessageChatHasProtectedContentDisableRequested.CONSTRUCTOR ->
                if ((content as TdApi.MessageChatHasProtectedContentDisableRequested).isExpired) {
                    UiText.of("🔒 [Protected-content disable request expired]")
                } else {
                    UiText.of("🔒 [Protected-content disable requested]")
                }
            TdApi.MessageTonConnectRequest.CONSTRUCTOR ->
                RemainingContentLabel.tonConnectLabel(
                    (content as TdApi.MessageTonConnectRequest).dappName.orEmpty(),
                )
            TdApi.MessageWidget.CONSTRUCTOR -> {
                val widget = content as TdApi.MessageWidget
                val captionText = widget.caption?.text ?: ""
                val caption = captionText.trim()
                UiText.of(if (caption.isEmpty()) "🧩 [Widget]" else "🧩 [Widget]\n$caption")
            }
            TdApi.MessageSuggestedPostDeclined.CONSTRUCTOR ->
                RemainingContentLabel.suggestedPostDeclinedLabel(
                    (content as TdApi.MessageSuggestedPostDeclined).comment.orEmpty(),
                )
            else -> giftText(content)
        }

    private fun giftText(content: TdApi.MessageContent): UiText? =
        when (content.constructor) {
            TdApi.MessageUpgradedGiftPurchaseOffer.CONSTRUCTOR ->
                RemainingContentLabel.giftOfferLabel(
                    (content as TdApi.MessageUpgradedGiftPurchaseOffer).gift?.title.orEmpty(),
                    rejected = false,
                    wasExpired = false,
                )
            TdApi.MessageUpgradedGiftOnChainPurchaseOffer.CONSTRUCTOR ->
                RemainingContentLabel.giftOfferLabel(
                    (content as TdApi.MessageUpgradedGiftOnChainPurchaseOffer).gift?.title.orEmpty(),
                    rejected = false,
                    wasExpired = false,
                )
            TdApi.MessageUpgradedGiftPurchaseOfferRejected.CONSTRUCTOR -> {
                val offer = content as TdApi.MessageUpgradedGiftPurchaseOfferRejected
                RemainingContentLabel.giftOfferLabel(
                    offer.gift?.title.orEmpty(),
                    rejected = true,
                    offer.wasExpired,
                )
            }
            else -> plainLabels[content.constructor]?.let { UiText.of(it) }
        }

    private val plainLabels =
        mapOf(
            TdApi.MessageBotInvite.CONSTRUCTOR to "🤖 [Bot invite]",
            TdApi.MessageChatAddedToCommunity.CONSTRUCTOR to "👥 [Chat added to a community]",
            TdApi.MessageChatJoinFromCommunity.CONSTRUCTOR to "👥 [Joined from a community]",
            TdApi.MessageChatRemovedFromCommunity.CONSTRUCTOR to "👥 [Chat removed from a community]",
            TdApi.MessageGiftedGrams.CONSTRUCTOR to "💎 [Gifted Grams]",
            TdApi.MessageManagedBotCreated.CONSTRUCTOR to "🤖 [Managed bot created]",
            TdApi.MessageRefundedUpgradedGift.CONSTRUCTOR to "🎁 [Upgraded gift refunded]",
            TdApi.MessageRichMessage.CONSTRUCTOR to "📄 [Rich message]",
            TdApi.MessageSuggestedPostApproved.CONSTRUCTOR to "📝 [Suggested post approved]",
            TdApi.MessageSuggestedPostApprovalFailed.CONSTRUCTOR to "📝 [Suggested post approval failed]",
            TdApi.MessageSuggestedPostPaid.CONSTRUCTOR to "📝 [Suggested post paid]",
            TdApi.MessageSuggestedPostRefunded.CONSTRUCTOR to "📝 [Suggested post refunded]",
            TdApi.MessageTonWalletTransfer.CONSTRUCTOR to "💎 [TON wallet transfer]",
            TdApi.MessageUnpaidMessagesAllowedByLink.CONSTRUCTOR to "🔗 [Unpaid messages allowed by link]",
        )
}
