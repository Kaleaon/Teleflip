package com.teleflip.app.ui

import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.model.MessageModel
import com.teleflip.app.telegram.TelegramManager

/**
 * Paid-media unlock: quote the Stars price, confirm, purchase, and
 * delegate low-balance recovery to [StarsTopUpRecoveryCoordinator].
 */
class PaidMediaDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val commitInputEngines: () -> Unit,
    private val starsTopUpRecovery: StarsTopUpRecoveryCoordinator,
    private val openMediaViewer: (MessageModel) -> Unit,
) {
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
                    is TelegramManager.StarsPurchaseResult.Success -> {
                        starsTopUpRecovery.clearPendingRecovery()
                        notify("Payment completed. Refreshing media…", false)
                    }
                    is TelegramManager.StarsPurchaseResult.Failure -> {
                        when (result.kind) {
                            TelegramManager.StarsPaymentErrorKind.INSUFFICIENT_STARS -> {
                                starsTopUpRecovery.promptInsufficientStars(
                                    StarsTopUpRecoveryCoordinator.RecoveryTarget.PaidMedia(
                                        quote = quote,
                                        message = msg,
                                        onRetry = { retryQuote ->
                                            attemptPaidMediaPurchase(msg, retryQuote, isRecoveryRetry = true)
                                        },
                                    ),
                                )
                            }
                            TelegramManager.StarsPaymentErrorKind.QUOTE_EXPIRED -> {
                                starsTopUpRecovery.clearPendingRecovery()
                                if (isRecoveryRetry) {
                                    showPaidMediaUnlockConfirmation(msg)
                                } else {
                                    notify(result.message, true)
                                }
                            }
                            else -> {
                                starsTopUpRecovery.clearPendingRecovery()
                                notify(result.message, true)
                            }
                        }
                    }
                }
            }
        }
    }
}
