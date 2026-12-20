package com.teleflip.app.ui

import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.annotation.VisibleForTesting
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.model.BoundedCache
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.PaidMessagePolicy
import com.teleflip.app.model.StarsPaymentErrorMatcher
import com.teleflip.app.telegram.PaidMessageSendError
import com.teleflip.app.telegram.PaidMessageSendErrorKind
import com.teleflip.app.telegram.TelegramManager

/**
 * Coordinates upfront paid-chat banner / Send-button labeling, explicit D-pad
 * confirmation before every paid outbound send, and recovery from
 * `ALLOW_PAYMENT_REQUIRED` and insufficient-Stars balance errors.
 */
@Suppress("LongParameterList")
class PaidMessageSendCoordinator(
    private val activity: AppCompatActivity,
    private val telegramManager: () -> TelegramManager,
    private val starsTopUpRecovery: () -> StarsTopUpRecoveryCoordinator,
    private val notify: (String, Boolean) -> Unit,
    private val layoutPaidMessageBanner: () -> View?,
    private val tvPaidMessageBannerText: () -> TextView?,
    private val btnSendMessage: () -> Button?,
    private val activeChat: () -> ChatModel?,
    private val isEditing: () -> Boolean,
    private val onPaidMessageStarCountChanged: ((Long) -> Unit)? = null,
) {
    private data class PendingPaidSend(
        val chat: ChatModel,
        val messageCount: Int,
        val onRestoreDraft: (() -> Unit)?,
        val onSendWithPrice: (Long) -> Unit,
    )

    private val lastSendByChatId = BoundedCache<Long, PendingPaidSend>(MAX_PENDING_SENDS)

    fun clear() {
        lastSendByChatId.clear()
    }

    @VisibleForTesting
    internal fun pendingSendCountForTesting(): Int = lastSendByChatId.size()

    @VisibleForTesting
    internal fun hasPendingSendForTesting(chatId: Long): Boolean = lastSendByChatId.containsKey(chatId)

    @VisibleForTesting
    internal fun pendingSendActionForTesting(chatId: Long): ((Long) -> Unit)? = lastSendByChatId[chatId]?.onSendWithPrice

    fun updateBannerAndSendButton(
        chatId: Long,
        editing: Boolean = isEditing(),
    ) {
        val price = telegramManager().getOutgoingPaidMessageStarCount(chatId)
        if (onPaidMessageStarCountChanged != null) {
            onPaidMessageStarCountChanged.invoke(price)
        } else {
            val banner = layoutPaidMessageBanner()
            val bannerText = tvPaidMessageBannerText()
            if (price > 0L) {
                val text = PaidMessagePolicy.bannerText(price)
                bannerText?.text = text
                bannerText?.contentDescription = text
                banner?.visibility = View.VISIBLE
            } else {
                banner?.visibility = View.GONE
            }
        }
        btnSendMessage()?.text = PaidMessagePolicy.sendButtonLabel(price, isEditing = editing)
    }

    fun confirmAndSend(
        chat: ChatModel,
        messageCount: Int = 1,
        isEditing: Boolean = false,
        onRestoreDraft: (() -> Unit)? = null,
        onCancel: () -> Unit = {},
        onConfirm: (paidStarCount: Long) -> Unit,
    ) {
        val price = telegramManager().getOutgoingPaidMessageStarCount(chat.id)
        if (!PaidMessagePolicy.shouldRequireConfirmation(price, isEditing)) {
            if (!isEditing) {
                lastSendByChatId[chat.id] = PendingPaidSend(chat, messageCount, onRestoreDraft, onConfirm)
            }
            onConfirm(0L)
            return
        }
        if (activity.isFinishing || activity.isDestroyed) return
        showConfirmDialog(
            chat = chat,
            starCountPerMessage = price,
            messageCount = messageCount,
            isPriceUpdate = false,
            onRestoreDraft = onRestoreDraft,
            onCancel = onCancel,
            onConfirm = onConfirm,
        )
    }

    fun handlePaidMessageSendError(error: PaidMessageSendError) {
        if (activity.isFinishing || activity.isDestroyed) return
        val pending = lastSendByChatId[error.chatId]
        val chat = pending?.chat ?: activeChat()?.takeIf { it.id == error.chatId }
        val recipientName = chat?.title ?: "this chat"
        val messageCount = pending?.messageCount ?: 1

        pending?.onRestoreDraft?.invoke()

        when (error.kind) {
            PaidMessageSendErrorKind.INSUFFICIENT_STARS ->
                handleInsufficientStarsError(error, pending, recipientName, messageCount)
            PaidMessageSendErrorKind.ALLOW_PAYMENT_REQUIRED ->
                handleAllowPaymentRequiredError(error, pending, chat, recipientName, messageCount)
        }
    }

    private fun handleInsufficientStarsError(
        error: PaidMessageSendError,
        pending: PendingPaidSend?,
        recipientName: String,
        messageCount: Int,
    ) {
        val starCount =
            error.requiredStars.takeIf { it > 0L }
                ?: telegramManager().getOutgoingPaidMessageStarCount(error.chatId).coerceAtLeast(1L)
        starsTopUpRecovery().promptInsufficientStars(
            StarsTopUpRecoveryCoordinator.RecoveryTarget.PaidMessage(
                recipientName = recipientName,
                starCount = starCount,
                messageCount = messageCount,
                onRetry = {
                    val retry = pending?.onSendWithPrice ?: return@PaidMessage
                    val currentPrice =
                        telegramManager().getOutgoingPaidMessageStarCount(error.chatId)
                            .takeIf { it > 0L } ?: starCount
                    lastSendByChatId.remove(error.chatId)
                    retry(currentPrice)
                },
            ),
        )
    }

    private fun handleAllowPaymentRequiredError(
        error: PaidMessageSendError,
        pending: PendingPaidSend?,
        chat: ChatModel?,
        recipientName: String,
        messageCount: Int,
    ) {
        telegramManager().refreshOutgoingPaidMessageStarCount(error.chatId, forceRefresh = true) { refreshedPrice ->
            if (activity.isFinishing || activity.isDestroyed) return@refreshOutgoingPaidMessageStarCount
            // The server's required-Stars hint is a floor: a
            // stale cached refresh below it would reconfirm at
            // a price the server just refused, looping the
            // error. Take whichever is higher.
            val effectivePrice = maxOf(refreshedPrice, error.requiredStars)
            if (effectivePrice <= 0L) {
                notify("This chat requires Telegram Stars to send messages.", true)
                return@refreshOutgoingPaidMessageStarCount
            }
            if (refreshedPrice < effectivePrice) {
                telegramManager().updateOutgoingPaidMessageStarCount(error.chatId, effectivePrice)
            }
            if (activeChat()?.id == error.chatId) {
                updateBannerAndSendButton(error.chatId)
            }
            val sendAction = pending?.onSendWithPrice
            if (sendAction != null) {
                val targetChat =
                    chat ?: ChatModel(
                        id = error.chatId,
                        title = recipientName,
                        lastMessage = "",
                        time = "",
                        unreadCount = 0,
                        chatType = com.teleflip.app.model.ChatType.DIRECT,
                        avatarLetters = "TG",
                        paidMessageStarCount = effectivePrice,
                    )
                showConfirmDialog(
                    chat = targetChat,
                    starCountPerMessage = effectivePrice,
                    messageCount = messageCount,
                    isPriceUpdate = true,
                    onRestoreDraft = pending.onRestoreDraft,
                    onCancel = {},
                    onConfirm = sendAction,
                )
            } else {
                notify(
                    "$recipientName requires $effectivePrice ${PaidMessagePolicy.starUnit(effectivePrice)} per message. Press Send to confirm.",
                    true,
                )
            }
        }
    }

    fun handleAlbumSendFailure(
        chat: ChatModel,
        messageCount: Int,
        errorMessage: String?,
        onRetry: (Long) -> Unit,
    ): Boolean {
        val msg = errorMessage.orEmpty()
        return when {
            StarsPaymentErrorMatcher.isAllowPaymentRequiredError(msg) -> {
                lastSendByChatId[chat.id] = PendingPaidSend(chat, messageCount, null, onRetry)
                handlePaidMessageSendError(
                    PaidMessageSendError(
                        chatId = chat.id,
                        kind = PaidMessageSendErrorKind.ALLOW_PAYMENT_REQUIRED,
                        rawMessage = msg,
                        requiredStars = StarsPaymentErrorMatcher.extractRequiredStars(msg) ?: 0L,
                    ),
                )
                true
            }
            StarsPaymentErrorMatcher.isInsufficientStarsError(msg) -> {
                lastSendByChatId[chat.id] = PendingPaidSend(chat, messageCount, null, onRetry)
                handlePaidMessageSendError(
                    PaidMessageSendError(
                        chatId = chat.id,
                        kind = PaidMessageSendErrorKind.INSUFFICIENT_STARS,
                        rawMessage = msg,
                        requiredStars = telegramManager().getOutgoingPaidMessageStarCount(chat.id),
                    ),
                )
                true
            }
            else -> false
        }
    }

    private fun showConfirmDialog(
        chat: ChatModel,
        starCountPerMessage: Long,
        messageCount: Int,
        isPriceUpdate: Boolean,
        onRestoreDraft: (() -> Unit)?,
        onCancel: () -> Unit,
        onConfirm: (Long) -> Unit,
    ) {
        val total = PaidMessagePolicy.totalStarCost(starCountPerMessage, messageCount)
        PromptDialog(
            activity,
            PromptSpec(
                title = PaidMessagePolicy.confirmTitle(isPriceUpdate = isPriceUpdate),
                message =
                    PaidMessagePolicy.confirmMessage(
                        recipientName = chat.title,
                        starCountPerMessage = starCountPerMessage,
                        messageCount = messageCount,
                        isPriceUpdate = isPriceUpdate,
                    ),
                positive =
                    PromptAction(PaidMessagePolicy.confirmButtonLabel(total)) {
                        lastSendByChatId[chat.id] =
                            PendingPaidSend(chat, messageCount, onRestoreDraft, onConfirm)
                        onConfirm(starCountPerMessage)
                    },
                negative =
                    PromptAction("Cancel") {
                        if (isPriceUpdate) {
                            lastSendByChatId.remove(chat.id)
                        }
                        onCancel()
                    },
                onCancel = {
                    if (isPriceUpdate) {
                        lastSendByChatId.remove(chat.id)
                    }
                    onCancel()
                },
            ),
        ).show()
    }

    companion object {
        internal const val MAX_PENDING_SENDS = 8
    }
}
