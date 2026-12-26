package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.browser.KeypadInputType
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.PaidReactorSummary
import com.teleflip.app.model.StarsPaymentErrorMatcher
import com.teleflip.app.model.UiText
import com.teleflip.app.model.ViewCountLabel
import com.teleflip.app.telegram.PaidReactionSenderChoice
import com.teleflip.app.telegram.TelegramManager

/**
 * D-pad menus for paid Star reactions on channel posts:
 * - Preset and custom numeric Star amount picker
 * - Public, anonymous, and owned-channel sender identity picker
 * - Explicit irreversible spend confirmation dialog
 * - Top-supporter leaderboard dialog
 * - Post-send paid reaction privacy update picker
 * - Insufficient-Stars recovery via [StarsTopUpRecoveryCoordinator]
 */
class PaidReactionMenus(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val starsTopUpRecovery: (() -> StarsTopUpRecoveryCoordinator)? = null,
) {
    fun showAmountPicker(msg: MessageModel) {
        if (activity.isFinishing || activity.isDestroyed) return
        val options = mutableListOf<MenuOption>()
        PRESET_STAR_AMOUNTS.forEach { amount ->
            val label = "⭐ $amount ${starUnit(amount)}"
            options.add(
                MenuOption(options.size + 1, label) {
                    showIdentityPicker(msg, amount)
                },
            )
        }
        options.add(
            MenuOption(options.size + 1, UiText.resource(R.string.menu_paid_reaction_menus_custom_amount)) {
                showCustomAmountDialog(msg)
            },
        )
        OptionsMenuDialog(activity, "Send Star Reaction", options).show()
    }

    private fun showCustomAmountDialog(msg: MessageModel) {
        if (activity.isFinishing || activity.isDestroyed) return
        KeypadTextDialog(
            context = activity,
            title = "Enter Star Amount",
            numeric = true,
            numericProfile = KeypadInputType.INTEGER,
            hint = "$MIN_STAR_AMOUNT - $MAX_STAR_AMOUNT",
            submitLabel = "Next",
        ) { raw ->
            val amount = raw.trim().toLongOrNull()
            if (amount == null || amount !in MIN_STAR_AMOUNT..MAX_STAR_AMOUNT) {
                notify("Enter a Star amount between $MIN_STAR_AMOUNT and $MAX_STAR_AMOUNT", true)
            } else {
                showIdentityPicker(msg, amount)
            }
        }.show()
    }

    fun showIdentityPicker(
        msg: MessageModel,
        starCount: Long,
    ) {
        telegramManager.fetchAvailablePaidReactionSenders(msg.chatId) { ownedChannels ->
            if (activity.isFinishing || activity.isDestroyed) return@fetchAvailablePaidReactionSenders
            val options = mutableListOf<MenuOption>()
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_paid_reaction_menus_public_show_my_name)) {
                    showSpendConfirmDialog(msg, starCount, PaidReactionSenderChoice.Regular)
                },
            )
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_paid_reaction_menus_anonymous_hide_my_name)) {
                    showSpendConfirmDialog(msg, starCount, PaidReactionSenderChoice.Anonymous)
                },
            )
            ownedChannels.forEach { channel ->
                options.add(
                    MenuOption(options.size + 1, UiText.resource(R.string.menu_paid_reaction_menus_channel, channel.title)) {
                        showSpendConfirmDialog(msg, starCount, channel)
                    },
                )
            }
            OptionsMenuDialog(activity, "Choose Sender Identity", options).show()
        }
    }

    fun showSpendConfirmDialog(
        msg: MessageModel,
        starCount: Long,
        senderChoice: PaidReactionSenderChoice,
    ) {
        if (activity.isFinishing || activity.isDestroyed) return
        val unit = starUnit(starCount)
        val identity = senderChoice.displayLabel()
        PromptDialog(
            activity,
            PromptSpec(
                title = "Confirm Star Reaction",
                message =
                    "Send $starCount Telegram $unit to this post as $identity?\n\n" +
                        "Star reactions cannot be removed or refunded once sent.",
                positive =
                    PromptAction("Send $starCount $unit") {
                        executePaidReactionSend(msg, starCount, senderChoice)
                    },
                negative = PromptAction("Cancel"),
            ),
        ).show()
    }

    private fun executePaidReactionSend(
        msg: MessageModel,
        starCount: Long,
        senderChoice: PaidReactionSenderChoice,
    ) {
        val unit = starUnit(starCount)
        telegramManager.addPaidMessageReaction(msg.chatId, msg.id, starCount, senderChoice) { success, error ->
            if (activity.isFinishing || activity.isDestroyed) return@addPaidMessageReaction
            if (success) {
                notify("Sent $starCount $unit reaction", false)
            } else if (StarsPaymentErrorMatcher.isInsufficientStarsError(error)) {
                val recovery = starsTopUpRecovery?.invoke()
                if (recovery != null) {
                    recovery.promptInsufficientStars(
                        StarsTopUpRecoveryCoordinator.RecoveryTarget.PaidReaction(
                            message = msg,
                            starCount = starCount,
                            senderIdentityLabel = senderChoice.displayLabel(),
                            onRetry = { executePaidReactionSend(msg, starCount, senderChoice) },
                        ),
                    )
                } else {
                    notify(StarsPaymentErrorMatcher.INSUFFICIENT_STARS_MESSAGE, true)
                }
            } else {
                notify(error ?: "Could not send Star reaction", true)
            }
        }
    }

    fun showLeaderboardDialog(msg: MessageModel) {
        if (msg.paidReactors.isEmpty()) {
            notify("No Star supporters yet", false)
            return
        }
        telegramManager.resolvePaidReactorNames(msg.paidReactors) { resolved ->
            if (activity.isFinishing || activity.isDestroyed) return@resolvePaidReactorNames
            val options = mutableListOf<MenuOption>()
            resolved.forEachIndexed { idx, reactor ->
                val label = formatLeaderboardEntry(idx + 1, reactor)
                options.add(
                    MenuOption(options.size + 1, label) {
                        notify(label, false)
                    },
                )
            }
            if (resolved.any { it.isMe }) {
                options.add(
                    MenuOption(options.size + 1, UiText.resource(R.string.menu_paid_reaction_menus_change_my_star_privacy)) {
                        showPrivacyPicker(msg)
                    },
                )
            }
            OptionsMenuDialog(activity, "Top Star Supporters", options).show()
        }
    }

    fun showPrivacyPicker(msg: MessageModel) {
        val myReactor = msg.paidReactors.firstOrNull { it.isMe }
        telegramManager.fetchAvailablePaidReactionSenders(msg.chatId) { ownedChannels ->
            if (activity.isFinishing || activity.isDestroyed) return@fetchAvailablePaidReactionSenders
            val options = mutableListOf<MenuOption>()
            val isRegularCurrent = myReactor != null && !myReactor.isAnonymous && !myReactor.isChatSender
            val isAnonCurrent = myReactor?.isAnonymous == true
            val regularPrefix = if (isRegularCurrent) "✓ " else ""
            val anonPrefix = if (isAnonCurrent) "✓ " else ""

            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_paid_reaction_menus_public_show_my_name_2, regularPrefix)) {
                    updatePrivacy(msg, PaidReactionSenderChoice.Regular)
                },
            )
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_paid_reaction_menus_anonymous_hide_my_name_2, anonPrefix)) {
                    updatePrivacy(msg, PaidReactionSenderChoice.Anonymous)
                },
            )
            ownedChannels.forEach { channel ->
                val isChannelCurrent = myReactor != null && myReactor.isChatSender && myReactor.senderId == channel.chatId
                val prefix = if (isChannelCurrent) "✓ " else ""
                options.add(
                    MenuOption(options.size + 1, UiText.resource(R.string.menu_paid_reaction_menus_channel_2, prefix, channel.title)) {
                        updatePrivacy(msg, channel)
                    },
                )
            }
            OptionsMenuDialog(activity, "Star Reaction Privacy", options).show()
        }
    }

    private fun updatePrivacy(
        msg: MessageModel,
        choice: PaidReactionSenderChoice,
    ) {
        telegramManager.setPaidMessageReactionType(msg.chatId, msg.id, choice) { success, error ->
            if (activity.isFinishing || activity.isDestroyed) return@setPaidMessageReactionType
            if (success) {
                notify("Updated Star reaction privacy to ${choice.displayLabel()}", false)
            } else {
                notify(error ?: "Could not update Star reaction privacy", true)
            }
        }
    }

    companion object {
        internal val PRESET_STAR_AMOUNTS = listOf(1L, 5L, 10L, 25L, 50L, 100L, 500L, 1000L)
        private const val MIN_STAR_AMOUNT = 1L
        private const val MAX_STAR_AMOUNT = 2500L

        private fun starUnit(stars: Long): String = if (stars == 1L) "Star" else "Stars"

        internal fun formatLeaderboardEntry(
            rank: Int,
            reactor: PaidReactorSummary,
        ): String {
            val baseName =
                if (reactor.isAnonymous) {
                    "Anonymous"
                } else {
                    reactor.senderName.ifBlank {
                        if (reactor.isChatSender) "Channel" else "User"
                    }
                }
            val youSuffix = if (reactor.isMe) " (You)" else ""
            val stars = ViewCountLabel.compact(reactor.starCount.coerceAtLeast(1L).toInt())
            return "#$rank $baseName$youSuffix — ⭐ $stars"
        }
    }
}
