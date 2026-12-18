// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.storage

import android.content.Context
import com.teleflip.app.model.SavedMessagesRecallPolicy

/**
 * Prefs-backed memory of the user's last viewed Saved Messages mode
 * (All Saved Messages or a specific source-chat topic), keyed per
 * account slot just like [ForumTopicMemory].
 */
object SavedMessagesMemory {
    private const val PREFS_NAME = "teleflip_prefs"

    fun remembered(context: Context): SavedMessagesRecallPolicy.RememberedMode? =
        SavedMessagesRecallPolicy.decode(
            context
                .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                .getString(key(context), null),
        )

    fun rememberAll(context: Context) {
        save(context, SavedMessagesRecallPolicy.RememberedMode(SavedMessagesRecallPolicy.Mode.ALL))
    }

    fun rememberTopic(
        context: Context,
        topicId: Long,
        topicTitle: String,
    ) {
        save(
            context,
            SavedMessagesRecallPolicy.RememberedMode(
                mode = SavedMessagesRecallPolicy.Mode.TOPIC,
                topicId = topicId,
                topicTitle = topicTitle,
            ),
        )
    }

    fun forget(context: Context) {
        context
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .remove(key(context))
            .apply()
    }

    private fun save(
        context: Context,
        mode: SavedMessagesRecallPolicy.RememberedMode,
    ) {
        context
            .getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putString(key(context), SavedMessagesRecallPolicy.encode(mode))
            .apply()
    }

    private fun key(context: Context): String = SavedMessagesRecallPolicy.rememberedKey(AccountSlots.activeSlot(context))
}
