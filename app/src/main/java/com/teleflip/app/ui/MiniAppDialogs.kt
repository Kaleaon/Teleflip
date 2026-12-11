// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.ui

import androidx.appcompat.app.AppCompatActivity
import com.teleflip.app.model.MessageModel
import com.teleflip.app.model.MiniAppPolicy
import com.teleflip.app.telegram.TelegramFeatures

/*
 * Mini Apps (parity queue B11 slice 1, Dec 10 2026): the confirm
 * + resolve + open flow for bot web-app buttons, in its own
 * holder so TelegramFeatureMenus stays under detekt's
 * TooManyFunctions threshold — the SharedMediaDialogs split.
 * The confirm prompt shows the host only: the resolved URL
 * carries signed init data. Failure is an honest toast.
 */
class MiniAppDialogs(
    private val activity: AppCompatActivity,
    private val api: () -> TelegramFeatures,
    private val confirm: (String, String, () -> Unit) -> Unit,
    private val notify: (String, Boolean) -> Unit,
    private val openMiniAppUrl: (String) -> Unit,
) {
    fun open(
        message: MessageModel,
        button: TelegramFeatures.BotButton,
        url: String,
        source: MiniAppPolicy.Source,
    ) {
        confirm("Open Mini App?", MiniAppPolicy.confirmText(button.label, url)) {
            api().openWebApp(message.chatId, button.botUserId, url, source) { result ->
                activity.runOnUiThread {
                    if (activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                    result.fold(
                        onSuccess = { resolved -> openMiniAppUrl(resolved) },
                        onFailure = { notify(MiniAppPolicy.failureLabel(it.message), true) },
                    )
                }
            }
        }
    }
}
