// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import org.drinkless.tdlib.TdApi

/** Star subscription TDLib requests as extensions on [TelegramFeatures]. */
fun TelegramFeatures.starSubscriptions(
    onlyExpiring: Boolean = false,
    offset: String = "",
    done: (Result<TdApi.StarSubscriptions>) -> Unit,
) = query(TdApi.GetStarSubscriptions(onlyExpiring, offset), done)

fun TelegramFeatures.editStarSubscription(
    subscriptionId: String,
    isCanceled: Boolean,
    done: (Result<TdApi.Ok>) -> Unit,
) {
    if (subscriptionId.isBlank()) {
        done(Result.failure(IllegalArgumentException("Missing subscription ID")))
        return
    }
    query(TdApi.EditStarSubscription(subscriptionId.trim(), isCanceled), done)
}

fun TelegramFeatures.reuseStarSubscription(
    subscriptionId: String,
    done: (Result<TdApi.Ok>) -> Unit,
) {
    if (subscriptionId.isBlank()) {
        done(Result.failure(IllegalArgumentException("Missing subscription ID")))
        return
    }
    query(TdApi.ReuseStarSubscription(subscriptionId.trim()), done)
}
