// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

/*
 * Remembered forum topic + Back behaviour (forum slice 4, Joe
 * Dec 10 2026 subgroup navigation), split from
 * ForumTopicNavPolicy for detekt's object function threshold.
 * Pure: no Android classes, plain-JUnit testable.
 */
object ForumTopicRecallPolicy {
    /** A topic remembered for one forum chat (slice 4). */
    data class RememberedTopic(
        val topicId: Long,
        val name: String,
    )

    /**
     * Prefs key for a chat's remembered topic. The account slot
     * is part of the key so one account's last topic can never
     * reopen under another account (same rule as the per-slot
     * chat cache). Chat ids are negative for supergroups, so
     * the id is kept verbatim after the slot.
     */
    fun rememberedTopicKey(
        slot: Int,
        chatId: Long,
    ): String = "pref_forum_last_topic_acct${slot}_$chatId"

    /** Encode a remembered topic as "topicId|name" for prefs. */
    fun encodeRememberedTopic(
        topicId: Long,
        name: String,
    ): String = "$topicId|${name.trim()}"

    /**
     * Decode a remembered topic, or null when nothing usable is
     * stored. The all-topics id, a missing separator, and a
     * non-numeric id all mean "no remembered topic" — the chat
     * then opens on its topic list instead of guessing. Only
     * the first separator splits, so names may contain "|".
     */
    fun decodeRememberedTopic(raw: String?): RememberedTopic? {
        if (raw.isNullOrBlank()) return null
        val separator = raw.indexOf('|')
        if (separator <= 0) return null
        val topicId = raw.substring(0, separator).toLongOrNull() ?: return null
        if (topicId == ForumTopicNavPolicy.ALL_TOPICS_ID) return null
        return RememberedTopic(topicId = topicId, name = raw.substring(separator + 1).trim())
    }

    /**
     * Topic to reopen when a forum chat is opened with no topic
     * chosen this session: the remembered one, so Joe lands
     * back where he left off instead of on the list every time.
     * Null means "show the topic list" (nothing remembered) or
     * "open the conversation as-is" (non-forum, a topic already
     * chosen, or a target message) — [entryFor] tells those
     * apart at the call site.
     */
    fun reopenTopic(
        isForum: Boolean,
        activeTopicId: Long,
        hasTargetMessage: Boolean,
        remembered: RememberedTopic?,
    ): RememberedTopic? = if (isForum && activeTopicId == ForumTopicNavPolicy.ALL_TOPICS_ID && !hasTargetMessage) remembered else null

    /** Where Back from a conversation should land. */
    enum class BackTarget {
        TOPIC_LIST,
        CHAT_LIST,
    }

    /**
     * Back from a forum topic conversation returns to that
     * chat's topic list (the subgroup's home), not all the way
     * out to the chat list; every other conversation backs out
     * to the chat list as before.
     */
    fun backTarget(isForum: Boolean): BackTarget = if (isForum) BackTarget.TOPIC_LIST else BackTarget.CHAT_LIST

    /** Row wording for the pin/unpin submenu entry. */
    fun pinMenuLabel(): String = "📌 Pin / Unpin a Topic..."

    /** Row wording for one topic in the pin/unpin submenu. */
    fun pinToggleLabel(topic: ForumTopicModel): String = if (topic.isPinned) "📌 Unpin '${topic.name}'" else "📌 Pin '${topic.name}'"
}
