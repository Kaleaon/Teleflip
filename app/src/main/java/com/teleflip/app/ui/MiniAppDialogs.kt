// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.model.ChatModel
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MiniAppPolicy
import com.teleflip.app.model.UserErrorFormatter
import com.teleflip.app.telegram.TelegramFeatures

/*
 * Mini Apps (parity queue B11 slice 1, Dec 10 2026): the confirm
 * + resolve + open flow for bot web-app buttons, in its own
 * holder so TelegramFeatureMenus stays under detekt's
 * TooManyFunctions threshold — the SharedMediaDialogs split.
 * The confirm prompt shows the host only: the resolved URL
 * carries signed init data. Failure is an honest toast.
 * Slice 2 adds the main-Mini-App and t.me app-link entries,
 * confirmed by bot/app name before TDLib resolves anything.
 */
class MiniAppDialogs(
    private val activity: AppCompatActivity,
    private val api: () -> TelegramFeatures,
    private val confirm: (String, String, () -> Unit) -> Unit,
    private val notify: (String, Boolean) -> Unit,
    private val openMiniApp: (MiniAppPolicy.LaunchSession) -> Unit,
) {
    fun open(
        message: MessageModel,
        button: TelegramFeatures.BotButton,
        url: String,
        source: MiniAppPolicy.Source,
    ) {
        confirm("Open Mini App?", MiniAppPolicy.confirmText(button.label, url)) {
            resolve { done -> api().openWebApp(message.chatId, button.botUserId, url, source, button.label, done) }
        }
    }

    /** Inline-results Web App button: no message, chat + bot known. */
    fun openInlineResults(
        chatId: Long,
        botUserId: Long,
        label: String,
        url: String,
    ) {
        confirm("Open Mini App?", MiniAppPolicy.confirmText(label, url)) {
            resolve { done ->
                api().openWebApp(chatId, botUserId, url, MiniAppPolicy.Source.INLINE, label, done)
            }
        }
    }

    /** Slice 2: the bot chat's main Mini App (Attach & Actions). */
    fun openMain(chat: ChatModel) {
        confirm("Open Mini App?", MiniAppPolicy.entryConfirmText(chat.title)) {
            resolve { done -> api().openMainWebApp(chat.id, done) }
        }
    }

    /** Slice 2: a t.me/<bot>/<app> link, from a message or deep link. */
    fun openLink(link: MiniAppPolicy.AppLink) {
        confirm("Open Mini App?", MiniAppPolicy.entryConfirmText("@${link.botUsername}/${link.shortName}")) {
            resolve { done -> api().openWebAppLink(link, done) }
        }
    }

    private fun resolve(call: ((Result<MiniAppPolicy.LaunchSession>) -> Unit) -> Unit) {
        call { result ->
            activity.runOnUiThread {
                if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                result.fold(
                    onSuccess = { resolved -> openMiniApp(resolved) },
                    onFailure = {
                        notify(UserErrorFormatter.formatCallbackError(it, "Could not open this Mini App"), true)
                    },
                )
            }
        }
    }
}
