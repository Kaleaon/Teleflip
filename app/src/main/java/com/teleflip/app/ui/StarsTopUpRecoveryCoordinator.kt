package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.PaidMessagePolicy
import com.teleflip.app.model.StarSubscriptionPolicy
import com.teleflip.app.telegram.TelegramManager

/**
 * Shared low-balance Telegram Stars recovery coordinator for paid media,
 * bot invoices, and Star channel subscriptions.
 *
 * Holds at most one pending recovery target at a time: shows the D-pad
 * insufficient-Stars dialog, launches `@PremiumBot`, routes Back navigation
 * to the originating chat (or chat list when started outside a conversation),
 * and prompts a D-pad retry dialog.
 */
class StarsTopUpRecoveryCoordinator(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val activeChat: () -> ChatModel?,
    private val openConversation: (ChatModel, Long?) -> Unit,
    private val showChatList: () -> Unit,
) {
    sealed class RecoveryTarget {
        abstract val requiredStars: Long
        abstract val actionDescription: String
        abstract val retryTitle: String
        abstract val retryMessage: String
        abstract val retryButtonLabel: String
        abstract val targetMessageId: Long?

        data class PaidMedia(
            val quote: TelegramManager.PaidMediaQuote,
            val message: MessageModel,
            val onRetry: (TelegramManager.PaidMediaQuote) -> Unit,
        ) : RecoveryTarget() {
            override val requiredStars: Long get() = quote.stars
            override val actionDescription: String get() = "unlock this media"
            override val retryTitle: String get() = "Retry Paid Media Unlock"
            override val retryMessage: String
                get() {
                    val unit = starUnit(quote.stars)
                    return "Pay ${quote.stars} Telegram $unit to unlock this media?"
                }
            override val retryButtonLabel: String get() = "Pay ${quote.stars} ${starUnit(quote.stars)}"
            override val targetMessageId: Long get() = quote.messageId
        }

        data class BotInvoice(
            val quote: TelegramManager.InvoiceQuote.Stars,
            val message: MessageModel,
            val title: String,
            val onRetry: (TelegramManager.InvoiceQuote.Stars) -> Unit,
        ) : RecoveryTarget() {
            private val isSubscription: Boolean get() = quote.subscriptionPeriodSeconds > 0
            private val recurringPriceText: String
                get() = StarSubscriptionPolicy.formatPricing(quote.stars, quote.subscriptionPeriodSeconds)

            override val requiredStars: Long get() = quote.stars
            override val actionDescription: String
                get() = if (isSubscription) "subscribe to $title" else "pay for $title"
            override val retryTitle: String
                get() = if (isSubscription) "Retry Bot Subscription" else "Retry Invoice Payment"
            override val retryMessage: String
                get() =
                    if (isSubscription) {
                        "Pay $recurringPriceText to subscribe to $title?"
                    } else {
                        val unit = starUnit(quote.stars)
                        "Pay ${quote.stars} Telegram $unit for $title?"
                    }
            override val retryButtonLabel: String
                get() =
                    if (isSubscription) {
                        "Pay $recurringPriceText"
                    } else {
                        "Pay ${quote.stars} ${starUnit(quote.stars)}"
                    }
            override val targetMessageId: Long get() = quote.messageId
        }

        data class StarSubscription(
            val quote: TelegramManager.SubscriptionInviteQuote,
            val inviteLink: String,
            val channelTitle: String,
            val priceText: String,
            val onRetry: (TelegramManager.SubscriptionInviteQuote) -> Unit,
        ) : RecoveryTarget() {
            override val requiredStars: Long get() = quote.stars
            override val actionDescription: String get() = "subscribe to $channelTitle"
            override val retryTitle: String get() = "Retry Star Subscription"
            override val retryMessage: String get() = "Pay $priceText to subscribe to $channelTitle?"
            override val retryButtonLabel: String get() = "Pay $priceText"
            override val targetMessageId: Long? get() = null
        }

        data class StarGift(
            override val requiredStars: Long,
            override val actionDescription: String,
            override val retryTitle: String,
            override val retryMessage: String,
            override val retryButtonLabel: String,
            override val targetMessageId: Long? = null,
            val onRetry: () -> Unit,
        ) : RecoveryTarget()

        data class PaidReaction(
            val message: MessageModel,
            val starCount: Long,
            val senderIdentityLabel: String,
            val onRetry: () -> Unit,
        ) : RecoveryTarget() {
            override val requiredStars: Long get() = starCount
            override val actionDescription: String get() = "send this Star reaction"
            override val retryTitle: String get() = "Retry Star Reaction"
            override val retryMessage: String
                get() {
                    val unit = starUnit(starCount)
                    return "Send $starCount Telegram $unit to this post as $senderIdentityLabel?"
                }
            override val retryButtonLabel: String get() = "Send $starCount ${starUnit(starCount)}"
            override val targetMessageId: Long get() = message.id
        }

        data class PaidMessage(
            val recipientName: String,
            val starCount: Long,
            val messageCount: Int = 1,
            val onRetry: () -> Unit,
        ) : RecoveryTarget() {
            override val requiredStars: Long
                get() = PaidMessagePolicy.totalStarCost(starCount, messageCount)
            override val actionDescription: String
                get() =
                    if (messageCount > 1) {
                        "send $messageCount items to $recipientName"
                    } else {
                        "send a message to $recipientName"
                    }
            override val retryTitle: String get() = "Retry Paid Message"
            override val retryMessage: String
                get() =
                    PaidMessagePolicy.confirmMessage(
                        recipientName = recipientName,
                        starCountPerMessage = starCount,
                        messageCount = messageCount,
                    )
            override val retryButtonLabel: String
                get() = PaidMessagePolicy.confirmButtonLabel(requiredStars)
            override val targetMessageId: Long? get() = null
        }
    }

    private data class PendingRecovery(
        val target: RecoveryTarget,
        val sourceChat: ChatModel?,
        val botChatId: Long? = null,
    )

    private var pendingRecovery: PendingRecovery? = null

    fun promptInsufficientStars(target: RecoveryTarget) {
        if (activity.isFinishing || activity.isDestroyed) return
        pendingRecovery = PendingRecovery(target = target, sourceChat = activeChat())
        val unit = starUnit(target.requiredStars)
        PromptDialog(
            activity,
            PromptSpec(
                title = "Insufficient Stars Balance",
                message =
                    "Your Telegram Stars balance is too low to ${target.actionDescription}.\n\n" +
                        "Required: ${target.requiredStars} $unit.\n" +
                        "Top up Stars with @${TelegramManager.PREMIUM_BOT_USERNAME}, " +
                        "then return here to complete the payment.",
                positive =
                    PromptAction("Top Up Stars") {
                        pendingRecovery = PendingRecovery(target = target, sourceChat = activeChat())
                        openPremiumBotForStarsTopUp()
                    },
                negative = PromptAction("Cancel") { clearPendingRecovery() },
                onCancel = { clearPendingRecovery() },
            ),
        ).show()
    }

    private fun openPremiumBotForStarsTopUp() {
        notify("Opening @${TelegramManager.PREMIUM_BOT_USERNAME}…", false)
        telegramManager.openPremiumBotChat { botChat, error ->
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                if (botChat != null) {
                    pendingRecovery = pendingRecovery?.copy(botChatId = botChat.id)
                    openConversation(botChat, null)
                } else {
                    clearPendingRecovery()
                    notify(error ?: "Could not open @${TelegramManager.PREMIUM_BOT_USERNAME}", true)
                }
            }
        }
    }

    fun returnFromTopUpIfActive(currentChat: ChatModel?): Boolean {
        val recovery = pendingRecovery
        val botId = recovery?.botChatId
        val handled =
            if (recovery != null && botId != null && currentChat?.id == botId) {
                val sourceChat = recovery.sourceChat
                if (sourceChat != null) {
                    openConversation(sourceChat, recovery.target.targetMessageId)
                } else {
                    showChatList()
                }
                true
            } else {
                false
            }
        return handled
    }

    fun maybePromptRetry(chat: ChatModel?) {
        val recovery = pendingRecovery ?: return
        val botId = recovery.botChatId ?: return
        val matchesSource =
            if (recovery.sourceChat != null) {
                chat?.id == recovery.sourceChat.id
            } else {
                chat == null
            }
        if (chat?.id != botId && matchesSource) {
            pendingRecovery = recovery.copy(botChatId = null)
            showRetryDialog(recovery.target)
        }
    }

    private fun showRetryDialog(target: RecoveryTarget) {
        if (activity.isFinishing || activity.isDestroyed) return
        PromptDialog(
            activity,
            PromptSpec(
                title = target.retryTitle,
                message = target.retryMessage,
                positive =
                    PromptAction(target.retryButtonLabel) {
                        when (target) {
                            is RecoveryTarget.PaidMedia -> target.onRetry(target.quote)
                            is RecoveryTarget.BotInvoice -> target.onRetry(target.quote)
                            is RecoveryTarget.StarSubscription -> target.onRetry(target.quote)
                            is RecoveryTarget.StarGift -> target.onRetry()
                            is RecoveryTarget.PaidReaction -> target.onRetry()
                            is RecoveryTarget.PaidMessage -> target.onRetry()
                        }
                    },
                negative = PromptAction("Cancel") { clearPendingRecovery() },
                onCancel = { clearPendingRecovery() },
            ),
        ).show()
    }

    fun clearPendingRecovery() {
        pendingRecovery = null
    }

    companion object {
        private fun starUnit(stars: Long): String = if (stars == 1L) "Star" else "Stars"
    }
}
