package com.teleflip.app.ui

import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.TelegramManager

/**
 * Paid-media unlock: quote the Stars price, confirm, purchase, and
 * recover when the balance is too low — top up with the Premium bot,
 * return to the source chat, and offer the retry. All dialogs are
 * D-pad focusable (positive button focused, left/right/up/down wired
 * between the two buttons).
 *
 * CODE-01 slice 20 (standards gap list §5): extracted verbatim from
 * `MainActivity`; toasts go through [notify], conversation and
 * media-viewer navigation through the lambdas. Behaviour unchanged;
 * the pending-recovery state lives here now.
 */
class PaidMediaDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val commitInputEngines: () -> Unit,
    private val activeChat: () -> ChatModel?,
    private val openConversation: (ChatModel, Long?) -> Unit,
    private val openMediaViewer: (MessageModel) -> Unit,
) {
    private data class PendingPaidMediaRecovery(
        val quote: TelegramManager.PaidMediaQuote,
        val message: MessageModel,
        val sourceChat: ChatModel?,
        val botChatId: Long? = null,
    )

    private var pendingPaidMediaRecovery: PendingPaidMediaRecovery? = null

    fun handlePaidMediaAction(msg: MessageModel) {
        if (msg.isPaidMediaLocked) {
            showPaidMediaUnlockConfirmation(msg)
        } else {
            openMediaViewer(msg)
        }
    }

    fun showPaidMediaUnlockConfirmation(msg: MessageModel) {
        commitInputEngines()
        notify("Checking Stars price…", false)
        telegramManager.quotePaidMedia(msg.chatId, msg.id) { quote, error ->
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                if (quote == null) {
                    notify(error ?: "Unable to load payment", true)
                } else {
                    val dialog =
                        AlertDialog.Builder(activity)
                            .setTitle("Unlock paid media")
                            .setMessage("Pay ${quote.stars} Telegram Stars to unlock this media?")
                            .setPositiveButton("Pay ${quote.stars} Stars") { _, _ ->
                                attemptPaidMediaPurchase(msg, quote, isRecoveryRetry = false)
                            }
                            .setNegativeButton("Cancel", null)
                            .create()
                    configureDpadAlertDialog(dialog)
                    dialog.show()
                }
            }
        }
    }

    private fun attemptPaidMediaPurchase(
        msg: MessageModel,
        quote: TelegramManager.PaidMediaQuote,
        isRecoveryRetry: Boolean,
    ) {
        notify("Processing payment…", false)
        telegramManager.purchasePaidMediaWithResult(quote) { result ->
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                when (result) {
                    is TelegramManager.PaidMediaPurchaseResult.Success -> {
                        clearPendingPaidMediaRecovery()
                        notify("Payment completed. Refreshing media…", false)
                    }
                    is TelegramManager.PaidMediaPurchaseResult.Failure -> {
                        when (result.kind) {
                            TelegramManager.PaidMediaPaymentErrorKind.INSUFFICIENT_STARS -> {
                                pendingPaidMediaRecovery =
                                    PendingPaidMediaRecovery(
                                        quote = quote,
                                        message = msg,
                                        sourceChat = activeChat(),
                                    )
                                showInsufficientStarsDialog(msg, quote)
                            }
                            TelegramManager.PaidMediaPaymentErrorKind.QUOTE_EXPIRED -> {
                                clearPendingPaidMediaRecovery()
                                if (isRecoveryRetry) {
                                    showPaidMediaUnlockConfirmation(msg)
                                } else {
                                    notify(result.message, true)
                                }
                            }
                            else -> {
                                notify(result.message, true)
                            }
                        }
                    }
                }
            }
        }
    }

    private fun showInsufficientStarsDialog(
        msg: MessageModel,
        quote: TelegramManager.PaidMediaQuote,
    ) {
        val starUnit = if (quote.stars == 1L) "Star" else "Stars"
        val dialog =
            AlertDialog.Builder(activity)
                .setTitle("Insufficient Stars Balance")
                .setMessage(
                    "Your Telegram Stars balance is too low to unlock this media.\n\n" +
                        "Required: ${quote.stars} $starUnit.\n" +
                        "Top up Stars with @${TelegramManager.PREMIUM_BOT_USERNAME}, then return here to complete the unlock.",
                )
                .setPositiveButton("Top Up Stars") { _, _ ->
                    pendingPaidMediaRecovery =
                        PendingPaidMediaRecovery(
                            quote = quote,
                            message = msg,
                            sourceChat = activeChat(),
                        )
                    openPremiumBotForStarsTopUp()
                }
                .setNegativeButton("Cancel") { _, _ ->
                    clearPendingPaidMediaRecovery()
                }
                .setOnCancelListener {
                    clearPendingPaidMediaRecovery()
                }
                .create()
        configureDpadAlertDialog(dialog)
        dialog.show()
    }

    private fun openPremiumBotForStarsTopUp() {
        notify("Opening @${TelegramManager.PREMIUM_BOT_USERNAME}…", false)
        telegramManager.openPremiumBotChat { botChat, error ->
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                if (botChat != null) {
                    pendingPaidMediaRecovery = pendingPaidMediaRecovery?.copy(botChatId = botChat.id)
                    openConversation(botChat, null)
                } else {
                    notify(error ?: "Could not open @${TelegramManager.PREMIUM_BOT_USERNAME}", true)
                }
            }
        }
    }

    fun returnFromPaidMediaTopUpIfActive(currentChat: ChatModel?): Boolean {
        val recovery = pendingPaidMediaRecovery ?: return false
        val sourceChat = recovery.sourceChat ?: return false
        if (currentChat == null || recovery.botChatId == null || currentChat.id != recovery.botChatId) {
            return false
        }
        openConversation(sourceChat, recovery.quote.messageId)
        return true
    }

    fun maybePromptPaidMediaRetry(chat: ChatModel) {
        val recovery = pendingPaidMediaRecovery ?: return
        val botId = recovery.botChatId ?: return
        if (chat.id != recovery.quote.chatId || chat.id == botId) return
        pendingPaidMediaRecovery = recovery.copy(botChatId = null)
        showPaidMediaRetryDialog(recovery.message, recovery.quote)
    }

    private fun showPaidMediaRetryDialog(
        msg: MessageModel,
        quote: TelegramManager.PaidMediaQuote,
    ) {
        val starUnit = if (quote.stars == 1L) "Star" else "Stars"
        val dialog =
            AlertDialog.Builder(activity)
                .setTitle("Retry Paid Media Unlock")
                .setMessage("Pay ${quote.stars} Telegram $starUnit to unlock this media?")
                .setPositiveButton("Pay ${quote.stars} $starUnit") { _, _ ->
                    attemptPaidMediaPurchase(msg, quote, isRecoveryRetry = true)
                }
                .setNegativeButton("Cancel") { _, _ ->
                    clearPendingPaidMediaRecovery()
                }
                .setOnCancelListener {
                    clearPendingPaidMediaRecovery()
                }
                .create()
        configureDpadAlertDialog(dialog)
        dialog.show()
    }

    private fun clearPendingPaidMediaRecovery() {
        pendingPaidMediaRecovery = null
    }

    private fun configureDpadAlertDialog(dialog: AlertDialog) {
        dialog.setOnShowListener {
            val positiveBtn = dialog.getButton(AlertDialog.BUTTON_POSITIVE)
            val negativeBtn = dialog.getButton(AlertDialog.BUTTON_NEGATIVE)
            positiveBtn?.isFocusable = true
            positiveBtn?.isFocusableInTouchMode = true
            negativeBtn?.isFocusable = true
            negativeBtn?.isFocusableInTouchMode = true
            if (positiveBtn != null && negativeBtn != null) {
                positiveBtn.nextFocusLeftId = negativeBtn.id
                positiveBtn.nextFocusUpId = negativeBtn.id
                negativeBtn.nextFocusRightId = positiveBtn.id
                negativeBtn.nextFocusDownId = positiveBtn.id
            }
            positiveBtn?.requestFocus()
        }
    }
}
