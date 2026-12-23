// TeleFlip - native Telegram client for Android flip/keypad phones.
// SPDX-License-Identifier: GPL-3.0-or-later
package com.teleflip.app.model

/*
 * Forum topic management policy (Manage Topics submenu):
 * determines which actions (rename, close/reopen, pin/unpin,
 * delete) are offered for a given topic based on cached user
 * rights and topic creator ownership, provides all menu/dialog/
 * toast copy, and holds pure cache-update helpers. Slice 567
 * adds marking the topic's poll votes read: a personal unread
 * clear, offered whenever the count is non-zero regardless of
 * manage rights, and only ever on Joe's explicit menu pick.
 *
 * Unknown rights (null) never block so TDLib remains the final
 * judge, matching ForumTopicGatePolicy.closedSendRefusal.
 * The General topic never offers Delete because Telegram only
 * allows hiding General.
 *
 * Pure: no Android classes, plain-JUnit testable.
 */
object ForumTopicManagePolicy {
    const val MANAGE_MENU_LABEL = "⚙ Manage Topics..."
    const val MANAGE_PICKER_TITLE = "Manage Topics"
    const val NO_ACTIONS_TOAST = "You don't have permission to manage this topic."

    enum class TopicAction {
        RENAME,
        TOGGLE_CLOSED,
        TOGGLE_PIN,
        MARK_MENTIONS_READ,
        MARK_REACTIONS_READ,
        MARK_POLL_VOTES_READ,
        DELETE,
    }

    /**
     * Cached chat-level admin rights relevant to topic management.
     * Null means rights have not been fetched yet (unknown) and
     * must stay non-blocking.
     */
    data class ChatRights(
        val canManageTopics: Boolean? = null,
        val canDeleteMessages: Boolean? = null,
    ) {
        /** Admins with canManageTopics or the topic creator may rename. */
        fun canRename(topic: ForumTopicModel): Boolean = canManageTopics != false || topic.isOutgoing

        /** Admins with canManageTopics or the topic creator may close or reopen. */
        fun canToggleClosed(topic: ForumTopicModel): Boolean = canManageTopics != false || topic.isOutgoing

        /** Admins with canManageTopics may pin or unpin topics. */
        fun canTogglePin(): Boolean = canManageTopics != false

        /**
         * Admins with canDeleteMessages or eligible topic creators may delete
         * non-General topics. The General topic can never be deleted.
         */
        fun canDelete(topic: ForumTopicModel): Boolean {
            if (ForumTopicGatePolicy.isGeneral(topic)) return false
            return canDeleteMessages != false || topic.isOutgoing
        }
    }

    /** Copy bundle for DestructiveActionDialog when confirming topic deletion. */
    data class DeletePromptCopy(
        val title: String,
        val message: String,
        val confirmLabel: String,
        val scopeLabel: String,
        val scopeDescription: String,
    )

    /** Ordered list of eligible management actions for [topic]. */
    fun eligibleActions(
        topic: ForumTopicModel,
        rights: ChatRights,
    ): List<TopicAction> =
        buildList {
            if (rights.canRename(topic)) add(TopicAction.RENAME)
            if (rights.canToggleClosed(topic)) add(TopicAction.TOGGLE_CLOSED)
            if (rights.canTogglePin()) add(TopicAction.TOGGLE_PIN)
            // Slices 567-569: clearing own unread
            // poll votes, mentions, or reactions
            // needs no manage rights.
            if (topic.unreadMentionCount > 0) add(TopicAction.MARK_MENTIONS_READ)
            if (topic.unreadReactionCount > 0) add(TopicAction.MARK_REACTIONS_READ)
            if (topic.unreadPollVoteCount > 0) add(TopicAction.MARK_POLL_VOTES_READ)
            if (rights.canDelete(topic)) add(TopicAction.DELETE)
        }

    /** Title of the Topic Actions dialog for [topic]. */
    fun topicActionsTitle(topic: ForumTopicModel): String {
        // Slice 523: creation date rides in the
        // title, keeping D-pad rows uncluttered.
        // Slice 524: a topic Joe created says so
        // too. isOutgoing is TDLib's creator flag
        // (already the manage-rights signal);
        // false is someone else's topic or
        // unknown and renders nothing. The raw
        // creatorId is never stored or shown.
        val yours = if (topic.isOutgoing) " (your topic)" else ""
        val created = ForumTopicCreationLabel.label(topic.creationDateSeconds)?.let { " $it" } ?: ""
        // Slice 528: last-activity date rides
        // in the title beside creation date.
        val lastMessage =
            ForumTopicLastMessageLabel.label(topic.lastMessageDateSeconds)?.let { " $it" } ?: ""
        // Slice 530: own-last-message-read
        // state rides in the title too.
        val ownRead =
            ForumTopicOwnReadLabel.label(topic.isOwnLastMessageRead)?.let { " $it" } ?: ""
        return "Topic Actions: ${topic.name}$yours$created$lastMessage$ownRead"
    }

    /** Row label for one action inside the Topic Actions dialog. */
    fun actionLabel(
        action: TopicAction,
        topic: ForumTopicModel,
    ): String =
        when (action) {
            TopicAction.RENAME -> "Rename topic"
            TopicAction.TOGGLE_CLOSED -> if (topic.isClosed) "Reopen topic" else "Close topic"
            TopicAction.TOGGLE_PIN -> if (topic.isPinned) "Unpin topic" else "Pin topic"
            TopicAction.MARK_MENTIONS_READ ->
                "@ Mark mentions read (${topic.unreadMentionCount})"
            TopicAction.MARK_REACTIONS_READ ->
                "❤ Mark reactions read (${topic.unreadReactionCount})"
            TopicAction.MARK_POLL_VOTES_READ ->
                "🗳 Mark poll votes read (${topic.unreadPollVoteCount})"
            TopicAction.DELETE -> "Delete topic"
        }

    /** Title of the KeypadTextDialog when renaming [topic]. */
    fun renameDialogTitle(topic: ForumTopicModel): String = "Rename “${topic.name}”"

    /** Confirmation toast after [action] succeeds on a topic. */
    fun actionToast(
        action: TopicAction,
        topicName: String,
        newState: Boolean = true,
    ): String =
        when (action) {
            TopicAction.RENAME -> "Renamed topic to ${ForumTopicCreatePolicy.normalizeName(topicName)}"
            TopicAction.TOGGLE_CLOSED ->
                if (newState) "Closed topic: $topicName" else "Reopened topic: $topicName"
            TopicAction.TOGGLE_PIN ->
                if (newState) "Pinned topic: $topicName" else "Unpinned topic: $topicName"
            TopicAction.MARK_MENTIONS_READ -> "Marked mentions read: $topicName"
            TopicAction.MARK_REACTIONS_READ -> "Marked reactions read: $topicName"
            TopicAction.MARK_POLL_VOTES_READ -> "Marked poll votes read: $topicName"
            TopicAction.DELETE -> "Deleted topic: $topicName"
        }

    /** Confirmation dialog copy warning that all messages in the topic will be removed. */
    fun deletePromptCopy(topicName: String): DeletePromptCopy {
        val cleanName = topicName.trim().ifBlank { "this topic" }
        return DeletePromptCopy(
            title = "Delete Topic?",
            message = "Delete topic “$cleanName” and all of its messages? This cannot be undone.",
            confirmLabel = "Delete Topic",
            scopeLabel = "Delete topic and messages",
            scopeDescription = "Permanently deletes “$cleanName” and all messages in it for everyone.",
        )
    }

    /** Pure cache update: rename [topicId] to [newName] in [topics]. */
    fun applyRename(
        topics: List<ForumTopicModel>,
        topicId: Long,
        newName: String,
    ): List<ForumTopicModel> {
        val normalized = ForumTopicCreatePolicy.normalizeName(newName)
        return topics.map { if (it.topicId == topicId) it.copy(name = normalized) else it }
    }

    /** Pure cache update: set closed state of [topicId] in [topics]. */
    fun applyClosed(
        topics: List<ForumTopicModel>,
        topicId: Long,
        isClosed: Boolean,
    ): List<ForumTopicModel> = topics.map { if (it.topicId == topicId) it.copy(isClosed = isClosed) else it }

    /** Pure cache update: remove [topicId] from [topics]. */
    fun applyDelete(
        topics: List<ForumTopicModel>,
        topicId: Long,
    ): List<ForumTopicModel> = topics.filterNot { it.topicId == topicId }

    /** Post-delete cleanup decision for memory and active topic selection. */
    data class DeleteCleanup(
        val forgetRemembered: Boolean,
        val nextActiveTopicId: Long,
    )

    /** Decide whether to forget remembered topic and whether to reset activeTopicId. */
    fun cleanupAfterDelete(
        activeTopicId: Long,
        rememberedTopicId: Long?,
        deletedTopicId: Long,
    ): DeleteCleanup =
        DeleteCleanup(
            forgetRemembered = rememberedTopicId == deletedTopicId,
            nextActiveTopicId =
                if (activeTopicId == deletedTopicId) ForumTopicNavPolicy.ALL_TOPICS_ID else activeTopicId,
        )
}
