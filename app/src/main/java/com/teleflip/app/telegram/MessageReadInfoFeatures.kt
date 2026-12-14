// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import org.drinkless.tdlib.TdApi

/** On-demand message viewers and read-date TDLib requests as extensions on [TelegramFeatures]. */
fun TelegramFeatures.messageViewers(
    chatId: Long,
    messageId: Long,
    done: (Result<List<TdApi.MessageViewer>>) -> Unit,
) {
    query<TdApi.MessageViewers>(TdApi.GetMessageViewers(chatId, messageId)) { result ->
        done(result.map { it.viewers?.filterNotNull().orEmpty() })
    }
}

fun TelegramFeatures.messageReadDate(
    chatId: Long,
    messageId: Long,
    done: (Result<TdApi.MessageReadDate>) -> Unit,
) = query(TdApi.GetMessageReadDate(chatId, messageId), done)
