package com.teleflip.app.model

/**
 * Per-subscriber thread inside an administered channel direct messages chat
 * (`TdApi.DirectMessagesChatTopic`).
 */
data class DirectMessagesTopicModel(
    val topicId: Long,
    val chatId: Long,
    val senderName: String,
    val order: Long = 0L,
    val unreadCount: Int = 0,
    val isMarkedAsUnread: Boolean = false,
    val lastMessagePreview: String = "",
    val lastMessageDateSeconds: Int = 0,
    val lastMessageIsOutgoing: Boolean = false,
    val canSendUnpaidMessages: Boolean = false,
)

/**
 * Pure policy for Channel Direct Messages permissions, admin inbox entry,
 * topic filtering, and ordering. Display labels live in [DirectMessagesLabels]
 * so neither object exceeds Detekt's per-object function budget.
 */
object DirectMessagesPolicy {
    const val ALL_TOPICS_ID = 0L

    /**
     * Channel owners, admins with Change Info, and admins with
     * Manage Direct Messages can configure channel direct messages.
     */
    fun canManageDirectMessages(
        status: GroupInfoEditPolicy.SelfStatus,
        adminCanChangeInfo: Boolean,
        adminCanManageDirectMessages: Boolean,
        isChannel: Boolean,
    ): Boolean {
        if (!isChannel) return false
        return when (status) {
            GroupInfoEditPolicy.SelfStatus.CREATOR -> true
            GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR ->
                adminCanChangeInfo || adminCanManageDirectMessages
            GroupInfoEditPolicy.SelfStatus.MEMBER,
            GroupInfoEditPolicy.SelfStatus.OTHER,
            -> false
        }
    }

    /**
     * Opening an administered direct messages group with no subscriber topic
     * selected yet lands in the keypad topics inbox.
     */
    fun shouldOpenTopicsInbox(
        isAdministeredDirectMessagesGroup: Boolean,
        activeTopicId: Long,
        hasTargetMessage: Boolean,
    ): Boolean = isAdministeredDirectMessagesGroup && activeTopicId == ALL_TOPICS_ID && !hasTargetMessage

    /**
     * Topic id whose history TDLib should fetch via
     * `GetDirectMessagesChatTopicHistory`, or [ALL_TOPICS_ID] otherwise.
     */
    fun historyTopicId(
        isAdministeredDirectMessagesGroup: Boolean,
        activeTopicId: Long,
    ): Long =
        if (isAdministeredDirectMessagesGroup && activeTopicId != ALL_TOPICS_ID) {
            activeTopicId
        } else {
            ALL_TOPICS_ID
        }

    /** Whether a message belongs to the currently selected subscriber topic. */
    fun belongsToTopic(
        messageThreadId: Long,
        activeTopicId: Long,
    ): Boolean = activeTopicId == ALL_TOPICS_ID || messageThreadId == activeTopicId

    /** Order subscriber topics by TDLib order descending, then latest message date. */
    fun sortTopics(topics: List<DirectMessagesTopicModel>): List<DirectMessagesTopicModel> =
        topics.sortedWith(
            compareByDescending<DirectMessagesTopicModel> { it.order }
                .thenByDescending { it.lastMessageDateSeconds }
                .thenByDescending { it.topicId },
        )
}

/**
 * Keypad menu titles, banners, and row labels for Channel Direct Messages
 * and the Admin Direct Messages Topics inbox.
 */
object DirectMessagesLabels {
    const val MESSAGE_CHANNEL_ACTION = "💬 Message Channel"
    const val TOPICS_INBOX_ACTION = "💬 Direct Messages Topics"
    const val SETTINGS_ROW_TITLE = "Direct Messages Settings..."
    const val SETTINGS_ROW_SUBTITLE = "Enable/disable or change Stars price"

    fun inboxTitle(chatTitle: String): String {
        val clean = chatTitle.trim()
        return if (clean.isEmpty()) "Direct Messages" else "Direct Messages ($clean)"
    }

    fun pricingBanner(
        isEnabled: Boolean,
        starCount: Long,
    ): String =
        when {
            !isEnabled -> "Direct Messages: Off"
            starCount > 0L ->
                "Direct Messages: On · ${PaidMessageSettingsPolicy.label(starCount)} per message"
            else -> "Direct Messages: On · Free"
        }

    fun settingsRowLabel(
        isEnabled: Boolean,
        starCount: Long,
    ): String =
        when {
            !isEnabled -> "Direct Messages: Off"
            starCount > 0L -> "Direct Messages: On (${PaidMessageSettingsPolicy.label(starCount)})"
            else -> "Direct Messages: On (Free)"
        }

    fun topicRowTitle(
        topic: DirectMessagesTopicModel,
        activeTopicId: Long,
        formattedTime: String = "",
    ): String {
        val prefix = if (topic.topicId == activeTopicId && activeTopicId != 0L) "▶ " else ""
        val name = topic.senderName.trim().ifEmpty { "Subscriber #${topic.topicId}" }
        val suffix =
            when {
                topic.unreadCount > 0 -> " (${topic.unreadCount})"
                topic.isMarkedAsUnread -> " (Unread)"
                formattedTime.isNotBlank() -> " · $formattedTime"
                else -> ""
            }
        return "$prefix$name$suffix"
    }

    fun topicRowSubtitle(topic: DirectMessagesTopicModel): String {
        val preview = topic.lastMessagePreview.trim()
        if (preview.isEmpty()) return ""
        return if (topic.lastMessageIsOutgoing) "You: $preview" else preview
    }

    fun presetOptionLabel(
        starCount: Long,
        isEnabled: Boolean,
        currentStarCount: Long,
    ): String {
        val isCurrent = isEnabled && starCount == currentStarCount
        val marker = if (isCurrent) "✅" else "⭐"
        val priceText =
            if (starCount <= 0L) {
                "Free (0 Stars)"
            } else {
                PaidMessageSettingsPolicy.label(starCount)
            }
        return "$marker $priceText"
    }
}
