// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

/**
 * Remembered Saved Messages mode and Back-navigation policy,
 * mirroring ForumTopicRecallPolicy. Pure: no Android classes.
 */
object SavedMessagesRecallPolicy {
    enum class Mode {
        HUB,
        ALL,
        TOPIC,
    }

    data class RememberedMode(
        val mode: Mode,
        val topicId: Long = 0L,
        val topicTitle: String = "",
    )

    enum class BackAction {
        CLEAR_FILTER,
        RETURN_TO_HUB,
        EXIT_TO_CHAT_LIST,
    }

    private const val PREFIX_ALL = "ALL"
    private const val PREFIX_TOPIC = "TOPIC|"

    fun rememberedKey(slot: Int): String = "pref_saved_messages_last_mode_acct$slot"

    fun encode(remembered: RememberedMode): String =
        when (remembered.mode) {
            Mode.ALL -> PREFIX_ALL
            Mode.TOPIC -> "$PREFIX_TOPIC${remembered.topicId}|${remembered.topicTitle.trim()}"
            Mode.HUB -> ""
        }

    fun decode(raw: String?): RememberedMode? {
        val trimmed = raw?.trim().orEmpty()
        return when {
            trimmed == PREFIX_ALL -> RememberedMode(Mode.ALL)
            trimmed.startsWith(PREFIX_TOPIC) -> decodeTopicPayload(trimmed.removePrefix(PREFIX_TOPIC))
            else -> null
        }
    }

    fun backAction(
        isSavedMessages: Boolean,
        hasActiveTagOrQueryFilter: Boolean,
    ): BackAction =
        when {
            !isSavedMessages -> BackAction.EXIT_TO_CHAT_LIST
            hasActiveTagOrQueryFilter -> BackAction.CLEAR_FILTER
            else -> BackAction.RETURN_TO_HUB
        }
}

private fun decodeTopicPayload(payload: String): SavedMessagesRecallPolicy.RememberedMode? {
    val sep = payload.indexOf('|')
    val topicId = if (sep > 0) payload.substring(0, sep).toLongOrNull() else null
    return if (topicId != null && topicId != SavedMessagesPolicy.ALL_SAVED_TOPIC_ID) {
        SavedMessagesRecallPolicy.RememberedMode(
            mode = SavedMessagesRecallPolicy.Mode.TOPIC,
            topicId = topicId,
            topicTitle = payload.substring(sep + 1).trim(),
        )
    } else {
        null
    }
}
