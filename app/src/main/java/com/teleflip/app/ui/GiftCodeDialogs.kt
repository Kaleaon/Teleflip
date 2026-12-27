// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.R
import com.teleflip.app.model.GiftCodePolicy
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.UiText
import com.teleflip.app.telegram.TelegramFeatures
import com.teleflip.app.telegram.TelegramManager
import com.teleflip.app.telegram.applyPremiumGiftCode
import com.teleflip.app.telegram.checkPremiumGiftCode
import org.drinkless.tdlib.TdApi

/**
 * Native D-pad preview and redemption dialogs for Telegram Premium gift codes.
 *
 * Raw gift codes are fetched on demand from TDLib via [TelegramFeatures.message]
 * and never persisted to message models, logs, or notification previews.
 */
class GiftCodeDialogs(
    private val activity: AppCompatActivity,
    private val manager: TelegramManager,
    private val api: () -> TelegramFeatures,
    private val menu: (String, List<MenuOption>) -> Unit,
    private val confirm: (String, String, () -> Unit) -> Unit,
    private val copy: (String) -> Unit,
    private val notify: (String, Boolean) -> Unit,
) {
    /** Fetch a gift code message on demand and open its preview dialog. */
    fun openFromMessage(message: MessageModel) {
        api().message(message.chatId, message.id) { result ->
            onUi {
                result.fold(
                    onSuccess = { tdMessage ->
                        val rawCode = (tdMessage.content as? TdApi.MessagePremiumGiftCode)?.code
                        val code = GiftCodePolicy.validCode(rawCode)
                        if (code == null) {
                            showError("Gift code is unavailable for this message.")
                        } else {
                            openByCode(code)
                        }
                    },
                    onFailure = { error ->
                        showError(GiftCodePolicy.formatError(error.message))
                    },
                )
            }
        }
    }

    /** Check a gift code via TDLib and display its D-pad preview dialog. */
    fun openByCode(rawCode: String) {
        val code = GiftCodePolicy.validCode(rawCode)
        if (code == null) {
            showError(GiftCodePolicy.formatError("GIFT_SLUG_INVALID"))
            return
        }
        api().checkPremiumGiftCode(code) { result ->
            onUi {
                result.fold(
                    onSuccess = { info -> resolveCreatorAndShow(code, info) },
                    onFailure = { error -> showError(GiftCodePolicy.formatError(error.message)) },
                )
            }
        }
    }

    /**
     * Dispatch a Telegram URL if it targets the gift code route.
     * Returns true when handled (either valid preview or invalid-code error).
     */
    fun tryOpenLink(url: String): Boolean {
        val code = GiftCodePolicy.parseGiftCodeLink(url)
        if (code != null) {
            openByCode(code)
            return true
        }
        if (GiftCodePolicy.isGiftCodeRoute(url)) {
            showError(GiftCodePolicy.formatError("GIFT_SLUG_INVALID"))
            return true
        }
        return false
    }

    /** Display a plain-text gift code status/error dialog with Redeem disabled. */
    fun showError(message: String) {
        onUi {
            menu("Premium Gift Code\n$message", listOf(MenuOption(1, UiText.resource(R.string.menu_gift_code_dialogs_close)) {}))
        }
    }

    private fun resolveCreatorAndShow(
        code: String,
        info: TdApi.PremiumGiftCodeInfo,
    ) {
        when (val creator = info.creatorId) {
            is TdApi.MessageSenderChat -> {
                val cachedTitle =
                    manager.chats.value
                        .firstOrNull { it.id == creator.chatId }
                        ?.title
                        ?.trim()
                        .orEmpty()
                if (cachedTitle.isNotEmpty()) {
                    showPreview(code, info, cachedTitle)
                } else {
                    api().chat(creator.chatId) { chatResult ->
                        onUi {
                            val title = chatResult.getOrNull()?.title?.trim().orEmpty()
                            showPreview(code, info, title)
                        }
                    }
                }
            }
            is TdApi.MessageSenderUser -> {
                val cachedTitle =
                    manager.chats.value
                        .firstOrNull { it.id == creator.userId }
                        ?.title
                        ?.trim()
                        .orEmpty()
                showPreview(code, info, cachedTitle)
            }
            else -> showPreview(code, info, "")
        }
    }

    private fun showPreview(
        code: String,
        info: TdApi.PremiumGiftCodeInfo,
        creatorLabel: String,
    ) {
        val summary =
            GiftCodePolicy.GiftCodeSummary(
                monthCount = info.monthCount,
                dayCount = info.dayCount,
                isFromGiveaway = info.isFromGiveaway,
                creatorLabel = creatorLabel,
                useDate = info.useDate,
                isClaimed = info.useDate > 0,
            )
        val infoLines = GiftCodePolicy.previewLines(summary)
        val options = mutableListOf<MenuOption>()
        if (!summary.isClaimed) {
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_gift_code_dialogs_redeem_gift_code)) {
                    confirmRedeem(code, info)
                },
            )
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_gift_code_dialogs_copy_gift_link)) {
                    copy(GiftCodePolicy.giftCodeUrl(code))
                },
            )
            infoLines.forEach { line ->
                options.add(MenuOption(options.size + 1, line) {})
            }
        } else {
            infoLines.forEach { line ->
                options.add(MenuOption(options.size + 1, line) {})
            }
            options.add(
                MenuOption(options.size + 1, UiText.resource(R.string.menu_gift_code_dialogs_copy_gift_link)) {
                    copy(GiftCodePolicy.giftCodeUrl(code))
                },
            )
            options.add(MenuOption(options.size + 1, UiText.resource(R.string.menu_gift_code_dialogs_close)) {})
        }
        menu("Premium Gift Code", options)
    }

    private fun confirmRedeem(
        code: String,
        info: TdApi.PremiumGiftCodeInfo,
    ) {
        confirm(
            "Redeem Gift Code?",
            GiftCodePolicy.confirmRedeemText(info.monthCount, info.dayCount),
        ) {
            api().applyPremiumGiftCode(code) { result ->
                onUi {
                    result.fold(
                        onSuccess = { notify("Telegram Premium activated!", false) },
                        onFailure = { error -> notify(GiftCodePolicy.formatError(error.message), true) },
                    )
                }
            }
        }
    }

    private fun onUi(block: () -> Unit) {
        activity.runOnUiThread {
            if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
            block()
        }
    }
}
