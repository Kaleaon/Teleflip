// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import org.drinkless.tdlib.TdApi

/**
 * TDLib Premium gift code queries on [TelegramFeatures], kept in a dedicated
 * extension file so [TelegramFeatures] stays under Detekt's TooManyFunctions
 * threshold (same pattern as StarSubscriptionFeatures.kt).
 */
fun TelegramFeatures.checkPremiumGiftCode(
    code: String,
    done: (Result<TdApi.PremiumGiftCodeInfo>) -> Unit,
) {
    val normalized = code.trim()
    if (normalized.isEmpty()) {
        done(Result.failure(IllegalArgumentException("GIFT_SLUG_INVALID")))
        return
    }
    query(TdApi.CheckPremiumGiftCode(normalized), done)
}

fun TelegramFeatures.applyPremiumGiftCode(
    code: String,
    done: (Result<TdApi.Ok>) -> Unit,
) {
    val normalized = code.trim()
    if (normalized.isEmpty()) {
        done(Result.failure(IllegalArgumentException("GIFT_SLUG_INVALID")))
        return
    }
    query(TdApi.ApplyPremiumGiftCode(normalized), done)
}
