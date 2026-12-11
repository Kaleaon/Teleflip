// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

/*
 * Supergroup forum-topic navigation (Joe, Dec 10 2026: proper
 * subgroup/topic navigation instead of one flattened chat). The
 * topic menu existed but was buried, opening a forum chat went
 * straight to the flattened conversation, topic rows hid their
 * unread counts, there was no way back to the all-topics view,
 * and the message filter leaked topic-less messages into every
 * topic. This policy holds the entry decision, the per-topic
 * message filter, topic ordering, and row wording for the D-pad
 * topic list. Pure: no Android classes, plain-JUnit testable.
 */
object ForumTopicNavPolicy {
    /** Active-topic id meaning "all topics, flattened" (escape hatch). */
    const val ALL_TOPICS_ID = 0L

    /** Telegram's General topic always has forum topic id 1. */
    const val GENERAL_TOPIC_ID = 1L

    /** Where opening a chat should land. */
    enum class Entry {
        TOPIC_LIST,
        CONVERSATION,
    }

    /**
     * A forum supergroup with no topic chosen yet opens on its
     * topic list, like other clients. A chosen topic, a deep
     * link / notification target message, and every non-forum
     * chat go straight to the conversation. Picking the
     * all-topics row from the topic list itself must bypass
     * this decision at the call site (its active id is
     * [ALL_TOPICS_ID], which would bounce back to the list).
     */
    fun entryFor(
        isForum: Boolean,
        activeTopicId: Long,
        hasTargetMessage: Boolean,
    ): Entry =
        if (isForum && activeTopicId == ALL_TOPICS_ID && !hasTargetMessage) {
            Entry.TOPIC_LIST
        } else {
            Entry.CONVERSATION
        }

    /**
     * Whether a message belongs in the active topic's view.
     * [messageThreadId] is the message's forum topic id, or 0
     * when TDLib reported no topic (service messages). Those
     * belong to General only — the old filter showed them in
     * every topic. The all-topics view shows everything.
     */
    fun belongsToTopic(
        messageThreadId: Long,
        activeTopicId: Long,
    ): Boolean =
        when (activeTopicId) {
            ALL_TOPICS_ID -> true
            GENERAL_TOPIC_ID -> messageThreadId == 0L || messageThreadId == GENERAL_TOPIC_ID
            else -> messageThreadId == activeTopicId
        }

    /**
     * Topic whose history TDLib should fetch, or [ALL_TOPICS_ID]
     * for whole-chat history. A chosen topic in a forum fetches
     * via GetForumTopicHistory so a busy sibling topic cannot
     * starve this topic's page; the all-topics view, a forum
     * with no topic chosen, and every non-forum chat keep
     * whole-chat GetChatHistory.
     */
    fun historyTopicId(
        isForum: Boolean,
        activeTopicId: Long,
    ): Long = if (isForum && activeTopicId != ALL_TOPICS_ID) activeTopicId else ALL_TOPICS_ID

    /** Pinned topics first; server order kept within each group. */
    fun sortTopics(topics: List<ForumTopicModel>): List<ForumTopicModel> = topics.sortedByDescending { it.isPinned }

    /** D-pad row wording for one topic, unread count included. */
    fun topicLabel(
        topic: ForumTopicModel,
        activeTopicId: Long,
    ): String {
        val activeMark = if (topic.topicId == activeTopicId) "✓ " else ""
        val pinBadge = if (topic.isPinned) "📌 " else ""
        val unread = if (topic.unreadCount > 0) " (${topic.unreadCount} unread)" else ""
        val closed = if (topic.isClosed) " 🔒" else ""
        return "$activeMark$pinBadge${topic.iconEmoji} ${topic.name}$unread$closed"
    }

    /** Row wording for the flattened all-topics escape hatch. */
    fun allTopicsLabel(activeTopicId: Long): String {
        val activeMark = if (activeTopicId == ALL_TOPICS_ID) "✓ " else ""
        return "$activeMark🧵 All Topics (flattened)"
    }
}
