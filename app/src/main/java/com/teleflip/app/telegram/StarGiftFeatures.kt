// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.telegram

import com.teleflip.app.model.StarGiftPolicy
import org.drinkless.tdlib.TdApi

/**
 * TDLib Star Gift queries and mutations on [TelegramFeatures], kept in a
 * dedicated extension file so [TelegramFeatures] stays under Detekt's
 * TooManyFunctions threshold (same pattern as GiftCodeFeatures.kt).
 */
fun TelegramFeatures.currentUser(done: (Result<TdApi.User>) -> Unit) {
    query(TdApi.GetMe(), done)
}

fun TelegramFeatures.receivedGifts(
    ownerId: TdApi.MessageSender,
    offset: String = "",
    limit: Int = StarGiftPolicy.PAGE_SIZE,
    done: (Result<TdApi.ReceivedGifts>) -> Unit,
) {
    val clampedLimit = limit.coerceIn(1, StarGiftPolicy.PAGE_SIZE)
    query(
        TdApi.GetReceivedGifts(
            "",
            ownerId,
            0,
            false,
            false,
            false,
            false,
            false,
            false,
            false,
            false,
            false,
            offset,
            clampedLimit,
        ),
        done,
    )
}

fun TelegramFeatures.receivedGift(
    receivedGiftId: String,
    done: (Result<TdApi.ReceivedGift>) -> Unit,
) {
    val normalized = receivedGiftId.trim()
    if (normalized.isEmpty()) {
        done(Result.failure(IllegalArgumentException("STARGIFT_NOT_FOUND")))
        return
    }
    query(TdApi.GetReceivedGift(normalized), done)
}

fun TelegramFeatures.toggleGiftSaved(
    receivedGiftId: String,
    isSaved: Boolean,
    done: (Result<TdApi.Ok>) -> Unit,
) {
    val normalized = receivedGiftId.trim()
    if (normalized.isEmpty()) {
        done(Result.failure(IllegalArgumentException("STARGIFT_NOT_FOUND")))
        return
    }
    query(TdApi.ToggleGiftIsSaved(normalized, isSaved), done)
}

fun TelegramFeatures.setPinnedGifts(
    ownerId: TdApi.MessageSender,
    receivedGiftIds: Array<String>,
    done: (Result<TdApi.Ok>) -> Unit,
) {
    query(TdApi.SetPinnedGifts(ownerId, receivedGiftIds), done)
}

fun TelegramFeatures.convertGiftToStars(
    receivedGiftId: String,
    done: (Result<TdApi.Ok>) -> Unit,
) {
    val normalized = receivedGiftId.trim()
    if (normalized.isEmpty()) {
        done(Result.failure(IllegalArgumentException("STARGIFT_NOT_FOUND")))
        return
    }
    query(TdApi.SellGift("", normalized), done)
}

fun TelegramFeatures.upgradeGift(
    receivedGiftId: String,
    keepOriginalDetails: Boolean = true,
    starCount: Long = 0L,
    done: (Result<TdApi.UpgradeGiftResult>) -> Unit,
) {
    val normalized = receivedGiftId.trim()
    if (normalized.isEmpty()) {
        done(Result.failure(IllegalArgumentException("STARGIFT_NOT_FOUND")))
        return
    }
    query(TdApi.UpgradeGift("", normalized, keepOriginalDetails, starCount), done)
}

fun TelegramFeatures.availableGifts(done: (Result<TdApi.AvailableGifts>) -> Unit) {
    query(TdApi.GetAvailableGifts(), done)
}

fun TelegramFeatures.sendStarGift(
    giftId: Long,
    ownerId: TdApi.MessageSender,
    text: String = "",
    isPrivate: Boolean = false,
    payForUpgrade: Boolean = false,
    done: (Result<TdApi.Ok>) -> Unit,
) {
    if (giftId <= 0L) {
        done(Result.failure(IllegalArgumentException("STARGIFT_NOT_FOUND")))
        return
    }
    val note = text.trim().take(StarGiftPolicy.MAX_NOTE_LENGTH)
    query(
        TdApi.SendGift(
            giftId,
            ownerId,
            TdApi.FormattedText(note, emptyArray()),
            isPrivate,
            payForUpgrade,
        ),
        done,
    )
}
