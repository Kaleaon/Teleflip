package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.GiveawayBoostPolicy
import com.teleflip.app.model.GiveawayLaunchPolicy
import com.teleflip.app.model.ReportChatPolicy
import com.teleflip.app.model.UiText
import com.teleflip.app.telegram.TelegramManager

/**
 * Report-chat flow, group/channel statistics, boost level with
 * prepaid-giveaway launch, and Premium/Stars/gifts menus.
 *
 * CODE-01 slice 11 (standards gap list §5): extracted verbatim
 * from `MainActivity`; toasts go through [notify]. Behaviour
 * unchanged: the same menus, the same `TelegramManager` calls.
 */
class ReportStatsDialogs(
    private val activity: AppCompatActivity,
    private val telegramManager: TelegramManager,
    private val notify: (String, Boolean) -> Unit,
    private val commitInputEngines: () -> Unit,
    private val openConversation: (ChatModel) -> Unit = {},
    private val openReceivedGifts: () -> Unit = {},
    private val openSendStarGift: () -> Unit = {},
) {
    /** C5: walk Telegram's report steps with D-pad menus. */
    fun showReportChatMenu(
        chat: ChatModel,
        messageIds: LongArray,
    ) {
        commitInputEngines()
        val options =
            listOf(
                MenuOption(1, UiText.resource(R.string.menu_report_stats_dialogs_start_report)) {
                    submitReportStep(chat, ByteArray(0), messageIds, "", 0)
                },
                MenuOption(2, UiText.resource(R.string.menu_report_stats_dialogs_cancel)) {},
            )
        OptionsMenuDialog(
            activity,
            ReportChatPolicy.startTitle(chat.title, messageIds.isNotEmpty()),
            options,
        ).show()
    }

    private fun submitReportStep(
        chat: ChatModel,
        optionId: ByteArray,
        messageIds: LongArray,
        text: String,
        stepCount: Int,
    ) {
        if (stepCount > ReportChatPolicy.MAX_STEPS) {
            notify(ReportChatPolicy.TOO_MANY_STEPS_MESSAGE, true)
            return
        }
        telegramManager.reportChat(chat.id, optionId, messageIds, text) { step, error ->
            when {
                error != null ->
                    notify(
                        com.teleflip.app.model.UserErrorFormatter.formatCallbackError(error, "Could not report this chat."),
                        true,
                    )
                step == null ->
                    notify("Could not report this chat", true)
                step is ReportChatPolicy.Step.Done ->
                    notify(ReportChatPolicy.doneMessage(chat.title), false)
                step is ReportChatPolicy.Step.ChooseOption ->
                    showReportOptionsMenu(chat, step, messageIds, stepCount)
                step is ReportChatPolicy.Step.EnterText ->
                    showReportTextDialog(chat, step, messageIds, stepCount)
                step is ReportChatPolicy.Step.MessagesRequired ->
                    notify(
                        ReportChatPolicy.MESSAGES_REQUIRED_MESSAGE,
                        true,
                    )
            }
        }
    }

    private fun showReportOptionsMenu(
        chat: ChatModel,
        step: ReportChatPolicy.Step.ChooseOption,
        messageIds: LongArray,
        stepCount: Int,
    ) {
        if (step.options.isEmpty()) {
            notify("Telegram offered no report options", true)
            return
        }
        val options =
            step.options.mapIndexed { idx, option ->
                MenuOption(idx + 1, ReportChatPolicy.optionLabel(option)) {
                    submitReportStep(
                        chat,
                        option.id,
                        messageIds,
                        "",
                        stepCount + 1,
                    )
                }
            }
        OptionsMenuDialog(
            activity,
            ReportChatPolicy.optionTitle(step.title),
            options,
        ).show()
    }

    private fun showReportTextDialog(
        chat: ChatModel,
        step: ReportChatPolicy.Step.EnterText,
        messageIds: LongArray,
        stepCount: Int,
    ) {
        KeypadTextDialog(
            activity,
            ReportChatPolicy.textPrompt(step.isOptional),
        ) { value ->
            val refusal = ReportChatPolicy.textRefusal(value, step.isOptional)
            if (refusal != null) {
                notify(refusal, true)
            } else {
                submitReportStep(
                    chat,
                    step.optionId,
                    messageIds,
                    value.trim(),
                    stepCount + 1,
                )
            }
        }
    }

    /** C6: group/channel statistics as D-pad menu rows. */
    fun showChatStatisticsMenu(chat: ChatModel) {
        commitInputEngines()
        telegramManager.loadChatStatistics(chat.id) { lines, error ->
            if (error != null) {
                notify(
                    com.teleflip.app.model.UserErrorFormatter.formatCallbackError(error, "Could not load chat statistics."),
                    true,
                )
                return@loadChatStatistics
            }
            if (lines.isEmpty()) {
                notify("No statistics for ${chat.title} yet", false)
                return@loadChatStatistics
            }
            val options =
                lines.mapIndexed { idx, line ->
                    MenuOption(idx + 1, line) {}
                }
            OptionsMenuDialog(
                activity,
                "📊 Statistics: ${chat.title}",
                options,
            ).show()
        }
    }

    /**
     * C13/D3: boost level and prepaid giveaways as D-pad
     * rows, with a launch row for each prepaid giveaway.
     */
    fun showChatBoostMenu(chat: ChatModel) {
        commitInputEngines()
        telegramManager.loadChatBoostStatus(chat.id) { lines, prepaid, error ->
            if (error != null) {
                notify(
                    com.teleflip.app.model.UserErrorFormatter.formatCallbackError(error, "Could not load boost status."),
                    true,
                )
                return@loadChatBoostStatus
            }
            if (lines.isEmpty()) {
                notify("No boost info for ${chat.title} yet", false)
                return@loadChatBoostStatus
            }
            val options = mutableListOf<MenuOption>()
            lines.forEach { line ->
                options.add(MenuOption(options.size + 1, line) {})
            }
            prepaid.filter { it.id != 0L }.forEach { giveaway ->
                options.add(
                    MenuOption(
                        options.size + 1,
                        GiveawayLaunchPolicy.launchLabel(giveaway),
                    ) {
                        showGiveawayLaunchMenu(chat, giveaway)
                    },
                )
            }
            OptionsMenuDialog(
                activity,
                "🚀 Boosts & Giveaways: ${chat.title}",
                options,
            ).show()
        }
    }

    /** D3: pick how long the giveaway runs before winners. */
    private fun showGiveawayLaunchMenu(
        chat: ChatModel,
        prepaid: GiveawayBoostPolicy.Prepaid,
    ) {
        val options =
            GiveawayLaunchPolicy.durationDays.mapIndexed { idx, days ->
                MenuOption(
                    idx + 1,
                    GiveawayLaunchPolicy.durationLabel(days),
                ) {
                    showGiveawayLaunchConfirm(chat, prepaid, days)
                }
            }
        OptionsMenuDialog(
            activity,
            GiveawayLaunchPolicy.launchLabel(prepaid),
            options,
        ).show()
    }

    /** D3: plain-words confirm before anything launches. */
    private fun showGiveawayLaunchConfirm(
        chat: ChatModel,
        prepaid: GiveawayBoostPolicy.Prepaid,
        days: Int,
    ) {
        val options =
            listOf(
                MenuOption(
                    1,
                    GiveawayLaunchPolicy.confirmLabel(prepaid, days),
                ) {},
                MenuOption(2, UiText.resource(R.string.menu_report_stats_dialogs_launch_giveaway)) {
                    val date =
                        GiveawayLaunchPolicy.selectionDate(
                            System.currentTimeMillis() / 1000,
                            days,
                        )
                    telegramManager.launchPrepaidGiveaway(
                        chat.id,
                        prepaid,
                        date,
                    ) { ok, error ->
                        if (ok) {
                            notify("Giveaway launched in ${chat.title}", false)
                            showChatBoostMenu(chat)
                        } else {
                            notify(
                                com.teleflip.app.model.UserErrorFormatter.formatCallbackError(error, "Could not launch giveaway."),
                                true,
                            )
                        }
                    }
                },
                MenuOption(3, UiText.resource(R.string.menu_report_stats_dialogs_cancel_2)) {},
            )
        OptionsMenuDialog(activity, "🎁 Launch giveaway?", options).show()
    }

    /** C11: Premium, Stars balance and gifts as D-pad rows. */
    fun showPremiumStarsMenu() {
        commitInputEngines()
        telegramManager.loadPremiumStars { lines, error ->
            if (error != null) {
                notify(
                    com.teleflip.app.model.UserErrorFormatter.formatCallbackError(error, "Could not load Premium & Stars."),
                    true,
                )
                return@loadPremiumStars
            }
            if (lines.isEmpty()) {
                notify("Nothing to show yet", false)
                return@loadPremiumStars
            }
            val giftsHeaderIdx = lines.indexOfFirst { it.startsWith("🎁 Gifts received:") }
            val nonGiftLines = if (giftsHeaderIdx >= 0) lines.take(giftsHeaderIdx) else lines
            val browseGiftsLabel =
                if (giftsHeaderIdx >= 0) {
                    val count = lines[giftsHeaderIdx].substringAfter("🎁 Gifts received:").trim().toIntOrNull()
                    if (count != null && count > 0) "🎁 Browse Received Gifts ($count)" else "🎁 Browse Received Gifts"
                } else {
                    "🎁 Browse Received Gifts"
                }
            val options =
                buildList {
                    add(
                        MenuOption(1, UiText.resource(R.string.menu_report_stats_dialogs_top_up_stars_with, TelegramManager.PREMIUM_BOT_USERNAME)) {
                            openPremiumBotForTopUp()
                        },
                    )
                    add(
                        MenuOption(2, browseGiftsLabel) {
                            openReceivedGifts()
                        },
                    )
                    add(
                        MenuOption(3, UiText.resource(R.string.menu_report_stats_dialogs_send_a_star_gift)) {
                            openSendStarGift()
                        },
                    )
                    nonGiftLines.forEach { line ->
                        add(MenuOption(size + 1, line) {})
                    }
                }
            OptionsMenuDialog(
                activity,
                "💎 Premium, Stars & Gifts",
                options,
            ).show()
        }
    }

    private fun openPremiumBotForTopUp() {
        notify("Opening @${TelegramManager.PREMIUM_BOT_USERNAME}…", false)
        telegramManager.openPremiumBotChat { botChat, error ->
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                if (botChat != null) {
                    openConversation(botChat)
                } else {
                    notify(error ?: "Could not open @${TelegramManager.PREMIUM_BOT_USERNAME}", true)
                }
            }
        }
    }
}
