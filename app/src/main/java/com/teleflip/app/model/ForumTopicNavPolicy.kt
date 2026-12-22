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

    /**
     * Merge one GetForumTopics page into the topics loaded so
     * far. A topic already loaded keeps its place but takes the
     * fresher page row; new topics append in page order. This
     * lets pagination past the first 100 topics run without
     * duplicating a topic that moved between pages.
     */
    fun mergeTopicPage(
        existing: List<ForumTopicModel>,
        page: List<ForumTopicModel>,
    ): List<ForumTopicModel> {
        val byId = LinkedHashMap<Long, ForumTopicModel>()
        for (topic in existing) byId[topic.topicId] = topic
        for (topic in page) byId[topic.topicId] = topic
        return byId.values.toList()
    }

    /**
     * Whether another GetForumTopics page is worth fetching:
     * TDLib says more topics exist than are loaded and gave a
     * next offset to fetch them from. A zero next offset or a
     * fully loaded list ends pagination, so a stale total can
     * never loop forever.
     */
    fun hasNextTopicPage(
        totalCount: Int,
        loadedCount: Int,
        nextOffsetForumTopicId: Int,
    ): Boolean = loadedCount < totalCount && nextOffsetForumTopicId != 0

    /**
     * Apply an UpdateForumTopicInfo (rename / close / hide) to
     * the cached topic list. Name and closed state come from
     * the update; unread count, pin and icon are kept from the
     * cached row because the info update does not carry them.
     * A hidden topic leaves the list — except General, which
     * stays flagged hidden so the menu can offer to show it
     * again (slice 5b). An unknown visible topic (created
     * elsewhere) is appended so it shows up without a reload.
     */
    fun applyTopicInfo(
        topics: List<ForumTopicModel>,
        topicId: Long,
        name: String,
        isClosed: Boolean,
        isHidden: Boolean,
        isNameImplicit: Boolean = false,
    ): List<ForumTopicModel> {
        if (isHidden && topicId != GENERAL_TOPIC_ID) {
            return topics.filterNot { it.topicId == topicId }
        }
        val known = topics.any { it.topicId == topicId }
        if (!known) {
            return topics +
                ForumTopicModel(
                    topicId = topicId,
                    name = name,
                    isClosed = isClosed,
                    isGeneral = topicId == GENERAL_TOPIC_ID,
                    isHidden = isHidden,
                    isNameImplicit = isNameImplicit,
                )
        }
        return topics.map { topic ->
            if (topic.topicId == topicId) {
                topic.copy(name = name, isClosed = isClosed, isHidden = isHidden, isNameImplicit = isNameImplicit)
            } else {
                topic
            }
        }
    }

    /**
     * Apply an UpdateForumTopic pin change to the cached list,
     * re-sorted pinned-first. The same update also carries the
     * topic's draft presence (slice 520) and unread mention /
     * reaction / poll-vote counts (slice 521), folded when
     * given; null keeps the cached value, so a pin-only fold
     * cannot clear them. Unknown topics are left
     * alone: the update carries no name, so inventing a row
     * would show a blank topic.
     */
    fun applyTopicPin(
        topics: List<ForumTopicModel>,
        topicId: Long,
        isPinned: Boolean,
        hasDraft: Boolean? = null,
        unreadMentionCount: Int? = null,
        unreadReactionCount: Int? = null,
        unreadPollVoteCount: Int? = null,
    ): List<ForumTopicModel> =
        sortTopics(
            topics.map { topic ->
                if (topic.topicId == topicId) {
                    topic.copy(
                        isPinned = isPinned,
                        hasDraft = hasDraft ?: topic.hasDraft,
                        unreadMentionCount = unreadMentionCount?.coerceAtLeast(0) ?: topic.unreadMentionCount,
                        unreadReactionCount = unreadReactionCount?.coerceAtLeast(0) ?: topic.unreadReactionCount,
                        unreadPollVoteCount = unreadPollVoteCount?.coerceAtLeast(0) ?: topic.unreadPollVoteCount,
                    )
                } else {
                    topic
                }
            },
        )

    /**
     * Pinned topics first, then TdApi.ForumTopic.order
     * descending (slice 527) so a topic appended by a live
     * info update or merged from a later page still lands
     * in server order instead of at the end. Unknown order
     * (0) keeps its relative place: the sort is stable.
     */
    fun sortTopics(topics: List<ForumTopicModel>): List<ForumTopicModel> =
        topics.sortedWith(
            compareByDescending<ForumTopicModel> { it.isPinned }
                .thenByDescending { it.order },
        )

    /** D-pad row wording for one topic, unread count included. */
    fun topicLabel(
        topic: ForumTopicModel,
        activeTopicId: Long,
    ): String {
        val activeMark = if (topic.topicId == activeTopicId) "✓ " else ""
        val pinBadge = if (topic.isPinned) "📌 " else ""
        val unread = if (topic.unreadCount > 0) " (${topic.unreadCount} unread)" else ""
        // Slices 518-519: unread mention / reaction /
        // poll-vote counts share the chat-level spoken
        // wording, parenthesized as one segment.
        val counts =
            ChatUnreadCountsLabel.contentDescription(
                topic.unreadMentionCount,
                topic.unreadReactionCount,
                topic.unreadPollVoteCount,
            )
                ?.let { " ($it)" } ?: ""
        val closed = if (topic.isClosed) " 🔒" else ""
        val autoNamed = if (topic.isNameImplicit) " (auto-named)" else ""
        // Slice 520: an unsent draft in this topic,
        // presence only, right after the name so it
        // is heard before the unread counts.
        val draft = if (topic.hasDraft) " (draft)" else ""
        // Slice 522: a muted topic says so right after
        // the name, before the unread counts it will
        // never alert about.
        val muted = if (topic.isMuted) " (muted)" else ""
        return "$activeMark$pinBadge${topic.iconEmoji} ${topic.name}$autoNamed$muted$draft$unread$counts$closed"
    }

    /** Row wording for the flattened all-topics escape hatch. */
    fun allTopicsLabel(activeTopicId: Long): String {
        val activeMark = if (activeTopicId == ALL_TOPICS_ID) "✓ " else ""
        return "$activeMark🧵 All Topics (flattened)"
    }
}
