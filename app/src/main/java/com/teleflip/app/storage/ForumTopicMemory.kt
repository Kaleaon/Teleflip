// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import android.content.Context
import com.teleflip.app.model.ForumTopicRecallPolicy

/*
 * Prefs-backed memory of the last forum topic opened in each
 * supergroup (forum slice 4, Joe Dec 10 2026 subgroup
 * navigation): reopening the group lands back in that topic
 * instead of on the topic list every time, and Back from the
 * topic returns to the list. Keys are per account slot (pure
 * ForumTopicRecallPolicy.rememberedTopicKey) so one account's
 * last topic never reopens under another. Choosing the
 * all-topics row clears the memory, so the next open shows
 * the topic list again.
 */
object ForumTopicMemory {
    private const val PREFS_NAME = "teleflip_prefs"

    fun remembered(
        context: Context,
        chatId: Long,
    ): ForumTopicRecallPolicy.RememberedTopic? =
        ForumTopicRecallPolicy.decodeRememberedTopic(
            context
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(key(context, chatId), null),
        )

    fun remember(
        context: Context,
        chatId: Long,
        topicId: Long,
        topicName: String,
    ) {
        context
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(key(context, chatId), ForumTopicRecallPolicy.encodeRememberedTopic(topicId, topicName))
            .apply()
    }

    fun forget(
        context: Context,
        chatId: Long,
    ) {
        context
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(key(context, chatId))
            .apply()
    }

    private fun key(
        context: Context,
        chatId: Long,
    ): String = ForumTopicRecallPolicy.rememberedTopicKey(AccountSlots.activeSlot(context), chatId)
}
