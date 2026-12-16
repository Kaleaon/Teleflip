// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import org.drinkless.tdlib.TdApi

/**
 * TDLib chat boost queries on [TelegramFeatures], kept in a dedicated
 * extension file so [TelegramFeatures] stays under Detekt's TooManyFunctions
 * threshold (same pattern as GiftCodeFeatures.kt).
 */
fun TelegramFeatures.getChatBoostStatus(
    chatId: Long,
    done: (Result<TdApi.ChatBoostStatus>) -> Unit,
) {
    if (chatId == 0L) {
        done(Result.failure(IllegalArgumentException("CHAT_INVALID")))
        return
    }
    query(TdApi.GetChatBoostStatus(chatId), done)
}

fun TelegramFeatures.getChatBoostSlots(done: (Result<TdApi.ChatBoostSlots>) -> Unit) {
    query(TdApi.GetAvailableChatBoostSlots(), done)
}

fun TelegramFeatures.boostChat(
    chatId: Long,
    slotIds: IntArray,
    done: (Result<TdApi.ChatBoostSlots>) -> Unit,
) {
    if (chatId == 0L) {
        done(Result.failure(IllegalArgumentException("CHAT_INVALID")))
        return
    }
    if (slotIds.isEmpty()) {
        done(Result.failure(IllegalArgumentException("NO_BOOST_SLOTS")))
        return
    }
    query(TdApi.BoostChat(chatId, slotIds), done)
}

fun TelegramFeatures.getChatBoostLinkInfo(
    url: String,
    done: (Result<TdApi.ChatBoostLinkInfo>) -> Unit,
) {
    val normalized = url.trim()
    if (normalized.isEmpty()) {
        done(Result.failure(IllegalArgumentException("BOOST_LINK_INVALID")))
        return
    }
    query(TdApi.GetChatBoostLinkInfo(normalized), done)
}
