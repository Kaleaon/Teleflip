package com.teleflip.app.model

import org.drinkless.tdlib.TdApi
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.TimeZone

/**
 * Pure-Kotlin policy, filter state, models, and formatting for the 48-hour
 * Recent Actions audit log (`GetChatEventLog`) in supergroups and channels.
 */
object ChatEventLogPolicy {
    const val DEFAULT_LIMIT = 50
    const val MAX_PREVIEW_LENGTH = 48

    /** All 15 boolean flags of TDLib `ChatEventLogFilters`, in display order. */
    enum class FilterKey(
        val label: String,
        val shortLabel: String,
    ) {
        MESSAGE_DELETIONS("Message Deletions", "Deletions"),
        MESSAGE_EDITS("Message Edits", "Edits"),
        MESSAGE_PINS("Message Pins", "Pins"),
        MEMBER_JOINS("Member Joins", "Joins"),
        MEMBER_LEAVES("Member Leaves", "Leaves"),
        MEMBER_INVITES("Member Invites", "Invites"),
        MEMBER_PROMOTIONS("Member Promotions", "Promotions"),
        MEMBER_RESTRICTIONS("Member Restrictions", "Restrictions"),
        MEMBER_TAG_CHANGES("Member Tag Changes", "Tags"),
        INFO_CHANGES("Info Changes", "Info"),
        SETTING_CHANGES("Setting Changes", "Settings"),
        INVITE_LINK_CHANGES("Invite Link Changes", "Invite Links"),
        FORUM_CHANGES("Forum Changes", "Forums"),
        VIDEO_CHAT_CHANGES("Video Chat Changes", "Video Chats"),
        SUBSCRIPTION_EXTENSIONS("Subscription Extensions", "Subscriptions"),
    }

    /** Immutable state of all 15 `ChatEventLogFilters` flags. */
    data class FilterState(
        val enabled: List<Boolean>,
    ) {
        init {
            require(enabled.size == FilterKey.values().size) {
                "FilterState requires one boolean per FilterKey"
            }
        }

        fun isEnabled(key: FilterKey): Boolean = enabled[key.ordinal]

        fun withFlag(
            key: FilterKey,
            value: Boolean,
        ): FilterState =
            copy(
                enabled =
                    enabled.mapIndexed { index, current ->
                        if (index == key.ordinal) value else current
                    },
            )

        fun enabledKeys(): List<FilterKey> = FilterKey.values().filter { isEnabled(it) }

        fun isAllEnabled(): Boolean = enabled.all { it }

        fun hasAnyEnabled(): Boolean = enabled.any { it }

        fun enabledCount(): Int = enabled.count { it }

        companion object {
            fun allEnabled(): FilterState = FilterState(List(FilterKey.values().size) { true })

            fun noneEnabled(): FilterState = FilterState(List(FilterKey.values().size) { false })

            fun only(vararg keys: FilterKey): FilterState {
                val keySet = keys.toSet()
                return FilterState(FilterKey.values().map { it in keySet })
            }
        }
    }

    data class Request(
        val query: String = "",
        val fromEventId: Long = 0L,
        val limit: Int = DEFAULT_LIMIT,
        val filters: FilterState = FilterState.allEnabled(),
        val userIds: List<Long> = emptyList(),
    )

    data class EventItem(
        val id: Long,
        val dateSeconds: Int,
        val actorUserId: Long?,
        val actorName: String,
        val summary: String,
        val fullDescription: String,
        val deletedMessageText: String? = null,
        val oldMessageText: String? = null,
        val newMessageText: String? = null,
    )

    data class Page(
        val events: List<EventItem>,
        val oldestEventId: Long,
        val hasMore: Boolean,
    )

    data class AdminOption(
        val userId: Long,
        val displayName: String,
        val roleLabel: String,
    )

    fun canViewEventLog(
        isSupergroup: Boolean,
        selfStatus: GroupInfoEditPolicy.SelfStatus,
    ): Boolean = accessRefusalReason(isSupergroup, selfStatus) == null

    fun accessRefusalReason(
        isSupergroup: Boolean,
        selfStatus: GroupInfoEditPolicy.SelfStatus,
    ): String? {
        if (!isSupergroup) {
            return "Recent Actions are only available in supergroups and channels"
        }
        return when (selfStatus) {
            GroupInfoEditPolicy.SelfStatus.CREATOR,
            GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR,
            -> null
            GroupInfoEditPolicy.SelfStatus.MEMBER,
            GroupInfoEditPolicy.SelfStatus.OTHER,
            -> "Administrator permissions are required to view Recent Actions"
        }
    }

    fun headerTitle(
        filters: FilterState,
        selectedAdmin: AdminOption?,
        searchQuery: String,
    ): String {
        val activeFilters =
            (if (!filters.isAllEnabled()) 1 else 0) +
                (if (selectedAdmin != null) 1 else 0) +
                (if (searchQuery.isNotBlank()) 1 else 0)
        return when {
            activeFilters == 0 -> "Recent Actions"
            !filters.isAllEnabled() && selectedAdmin == null && searchQuery.isBlank() -> {
                val count = filters.enabledCount()
                val noun = if (count == 1) "filter" else "filters"
                "Recent Actions ($count $noun)"
            }
            activeFilters == 1 -> "Recent Actions (1 filter)"
            else -> "Recent Actions ($activeFilters filters)"
        }
    }

    fun filterEventsRowLabel(filters: FilterState): String {
        if (filters.isAllEnabled()) return "Filter Events: All"
        val enabled = filters.enabledKeys()
        return when {
            enabled.isEmpty() -> "Filter Events: None"
            enabled.size <= 2 -> "Filter Events: ${enabled.joinToString(", ") { it.shortLabel }}"
            else -> "Filter Events: ${enabled.size} selected"
        }
    }

    fun filterAdminRowLabel(selectedAdmin: AdminOption?): String =
        if (selectedAdmin == null) {
            "Filter by Admin: All Admins"
        } else {
            "Filter by Admin: ${selectedAdmin.displayName}"
        }

    fun searchRowLabel(query: String): String {
        val trimmed = query.trim()
        return if (trimmed.isEmpty()) {
            "Search Log..."
        } else {
            "Search Log: \"${truncatePreview(trimmed, 24)}\""
        }
    }

    fun filterToggleLabel(
        key: FilterKey,
        enabled: Boolean,
    ): String = "${if (enabled) "✅" else "⬜"} ${key.label}"

    fun formatTimestamp(
        dateSeconds: Int,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        if (dateSeconds <= 0) return "--:--"
        val eventMillis = dateSeconds.toLong() * 1000L
        val eventCal = Calendar.getInstance(timeZone).apply { timeInMillis = eventMillis }
        val nowCal = Calendar.getInstance(timeZone).apply { timeInMillis = nowMillis }
        val sameDay =
            eventCal.get(Calendar.YEAR) == nowCal.get(Calendar.YEAR) &&
                eventCal.get(Calendar.DAY_OF_YEAR) == nowCal.get(Calendar.DAY_OF_YEAR)
        val pattern = if (sameDay) "HH:mm" else "MMM d HH:mm"
        return SimpleDateFormat(pattern, Locale.US).apply { this.timeZone = timeZone }.format(Date(eventMillis))
    }

    fun formatRowLabel(
        item: EventItem,
        nowMillis: Long = System.currentTimeMillis(),
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        val stamp = formatTimestamp(item.dateSeconds, nowMillis, timeZone)
        return "$stamp ${item.actorName} ${item.summary}"
    }

    fun formatDetailHeader(
        item: EventItem,
        timeZone: TimeZone = TimeZone.getDefault(),
    ): String {
        val fullStamp =
            if (item.dateSeconds > 0) {
                SimpleDateFormat("MMM d, yyyy HH:mm:ss", Locale.US)
                    .apply { this.timeZone = timeZone }
                    .format(Date(item.dateSeconds.toLong() * 1000L))
            } else {
                "Unknown time"
            }
        val lines = mutableListOf<String>()
        lines.add("Recent Action Details")
        lines.add("Actor: ${item.actorName}")
        lines.add("Time: $fullStamp")
        lines.add("Action: ${item.fullDescription}")
        if (!item.deletedMessageText.isNullOrBlank()) {
            lines.add("")
            lines.add("Message:")
            lines.add(item.deletedMessageText)
        }
        if (item.oldMessageText != null || item.newMessageText != null) {
            lines.add("")
            lines.add("Before:")
            lines.add(item.oldMessageText.orEmpty().ifBlank { "[Empty]" })
            lines.add("")
            lines.add("After:")
            lines.add(item.newMessageText.orEmpty().ifBlank { "[Empty]" })
        }
        return lines.joinToString("\n")
    }
}

/**
 * Maps between [ChatEventLogPolicy.FilterState] and TDLib `ChatEventLogFilters`,
 * and formats `TdApi.ChatEventAction` subclasses into concise summaries and
 * full inspection details.
 */
object ChatEventLogActionFormatter {
    data class FormattedAction(
        val summary: String,
        val fullDescription: String,
        val deletedMessageText: String? = null,
        val oldMessageText: String? = null,
        val newMessageText: String? = null,
    )

    fun toTdFilters(state: ChatEventLogPolicy.FilterState): TdApi.ChatEventLogFilters =
        TdApi.ChatEventLogFilters().apply {
            messageEdits = state.isEnabled(ChatEventLogPolicy.FilterKey.MESSAGE_EDITS)
            messageDeletions = state.isEnabled(ChatEventLogPolicy.FilterKey.MESSAGE_DELETIONS)
            messagePins = state.isEnabled(ChatEventLogPolicy.FilterKey.MESSAGE_PINS)
            memberJoins = state.isEnabled(ChatEventLogPolicy.FilterKey.MEMBER_JOINS)
            memberLeaves = state.isEnabled(ChatEventLogPolicy.FilterKey.MEMBER_LEAVES)
            memberInvites = state.isEnabled(ChatEventLogPolicy.FilterKey.MEMBER_INVITES)
            memberPromotions = state.isEnabled(ChatEventLogPolicy.FilterKey.MEMBER_PROMOTIONS)
            memberRestrictions = state.isEnabled(ChatEventLogPolicy.FilterKey.MEMBER_RESTRICTIONS)
            memberTagChanges = state.isEnabled(ChatEventLogPolicy.FilterKey.MEMBER_TAG_CHANGES)
            infoChanges = state.isEnabled(ChatEventLogPolicy.FilterKey.INFO_CHANGES)
            settingChanges = state.isEnabled(ChatEventLogPolicy.FilterKey.SETTING_CHANGES)
            inviteLinkChanges = state.isEnabled(ChatEventLogPolicy.FilterKey.INVITE_LINK_CHANGES)
            forumChanges = state.isEnabled(ChatEventLogPolicy.FilterKey.FORUM_CHANGES)
            videoChatChanges = state.isEnabled(ChatEventLogPolicy.FilterKey.VIDEO_CHAT_CHANGES)
            subscriptionExtensions = state.isEnabled(ChatEventLogPolicy.FilterKey.SUBSCRIPTION_EXTENSIONS)
        }

    fun fromTdFilters(filters: TdApi.ChatEventLogFilters): ChatEventLogPolicy.FilterState =
        ChatEventLogPolicy.FilterState(
            listOf(
                filters.messageDeletions,
                filters.messageEdits,
                filters.messagePins,
                filters.memberJoins,
                filters.memberLeaves,
                filters.memberInvites,
                filters.memberPromotions,
                filters.memberRestrictions,
                filters.memberTagChanges,
                filters.infoChanges,
                filters.settingChanges,
                filters.inviteLinkChanges,
                filters.forumChanges,
                filters.videoChatChanges,
                filters.subscriptionExtensions,
            ),
        )

    fun formatAction(
        action: TdApi.ChatEventAction?,
        resolveUserName: (Long) -> String = { userId -> "User $userId" },
    ): FormattedAction {
        if (action == null) {
            return FormattedAction("performed chat action", "Performed chat action")
        }
        return formatMessageAction(action)
            ?: formatMemberAction(action, resolveUserName)
            ?: formatInfoOrSettingAction(action)
            ?: formatInviteOrCallAction(action)
            ?: formatForumAction(action)
            ?: fallbackAction(action)
    }
}

private fun formatMessageAction(action: TdApi.ChatEventAction): ChatEventLogActionFormatter.FormattedAction? =
    when (action) {
        is TdApi.ChatEventMessageDeleted -> {
            val text = extractMessageText(action.message)
            val preview = truncatePreview(text)
            ChatEventLogActionFormatter.FormattedAction(
                summary = if (preview.isNotEmpty()) "deleted message — $preview" else "deleted message",
                fullDescription = "Deleted a message",
                deletedMessageText = text,
            )
        }
        is TdApi.ChatEventMessageEdited -> {
            val oldText = extractMessageText(action.oldMessage)
            val newText = extractMessageText(action.newMessage)
            val preview = truncatePreview(newText.ifBlank { oldText })
            ChatEventLogActionFormatter.FormattedAction(
                summary = if (preview.isNotEmpty()) "edited message — $preview" else "edited message",
                fullDescription = "Edited a message",
                oldMessageText = oldText,
                newMessageText = newText,
            )
        }
        is TdApi.ChatEventMessagePinned -> {
            val text = extractMessageText(action.message)
            val preview = truncatePreview(text)
            ChatEventLogActionFormatter.FormattedAction(
                summary = if (preview.isNotEmpty()) "pinned message — $preview" else "pinned message",
                fullDescription = "Pinned a message",
                deletedMessageText = text,
            )
        }
        is TdApi.ChatEventMessageUnpinned -> {
            val text = extractMessageText(action.message)
            val preview = truncatePreview(text)
            ChatEventLogActionFormatter.FormattedAction(
                summary = if (preview.isNotEmpty()) "unpinned message — $preview" else "unpinned message",
                fullDescription = "Unpinned a message",
                deletedMessageText = text,
            )
        }
        is TdApi.ChatEventPollStopped -> {
            val text = extractMessageText(action.message)
            val preview = truncatePreview(text)
            ChatEventLogActionFormatter.FormattedAction(
                summary = if (preview.isNotEmpty()) "stopped poll — $preview" else "stopped poll",
                fullDescription = "Stopped a poll",
                deletedMessageText = text,
            )
        }
        else -> null
    }

private fun formatMemberAction(
    action: TdApi.ChatEventAction,
    resolveUserName: (Long) -> String,
): ChatEventLogActionFormatter.FormattedAction? =
    when (action) {
        is TdApi.ChatEventMemberJoined ->
            ChatEventLogActionFormatter.FormattedAction("joined the chat", "Joined the chat")
        is TdApi.ChatEventMemberJoinedByInviteLink -> {
            val label = action.inviteLink?.name?.takeIf { it.isNotBlank() } ?: "invite link"
            ChatEventLogActionFormatter.FormattedAction(
                summary = "joined via $label",
                fullDescription = "Joined via invite link ($label)",
            )
        }
        is TdApi.ChatEventMemberJoinedByRequest -> {
            val approver = resolveUserName(action.approverUserId)
            ChatEventLogActionFormatter.FormattedAction(
                summary = "joined by request (approved by $approver)",
                fullDescription = "Joined by request (approved by $approver)",
            )
        }
        is TdApi.ChatEventMemberLeft ->
            ChatEventLogActionFormatter.FormattedAction("left the chat", "Left the chat")
        is TdApi.ChatEventMemberInvited -> {
            val target = resolveUserName(action.userId)
            ChatEventLogActionFormatter.FormattedAction("invited $target", "Invited $target")
        }
        is TdApi.ChatEventMemberPromoted -> formatMemberPromotion(action, resolveUserName)
        is TdApi.ChatEventMemberRestricted -> formatMemberRestriction(action, resolveUserName)
        is TdApi.ChatEventMemberTagChanged -> formatMemberTagChange(action, resolveUserName)
        is TdApi.ChatEventMemberSubscriptionExtended -> {
            val target = resolveUserName(action.userId)
            ChatEventLogActionFormatter.FormattedAction(
                summary = "extended subscription for $target",
                fullDescription = "Extended subscription for $target",
            )
        }
        else -> null
    }

private fun formatMemberPromotion(
    action: TdApi.ChatEventMemberPromoted,
    resolveUserName: (Long) -> String,
): ChatEventLogActionFormatter.FormattedAction {
    val target = resolveUserName(action.userId)
    val verb =
        when {
            action.newStatus is TdApi.ChatMemberStatusAdministrator &&
                action.oldStatus !is TdApi.ChatMemberStatusAdministrator -> "promoted $target to admin"
            action.newStatus !is TdApi.ChatMemberStatusAdministrator &&
                action.oldStatus is TdApi.ChatMemberStatusAdministrator -> "demoted $target from admin"
            else -> "changed admin rights for $target"
        }
    return ChatEventLogActionFormatter.FormattedAction(
        summary = verb,
        fullDescription = verb.replaceFirstChar { it.uppercaseChar() },
    )
}

private fun formatMemberRestriction(
    action: TdApi.ChatEventMemberRestricted,
    resolveUserName: (Long) -> String,
): ChatEventLogActionFormatter.FormattedAction {
    val target =
        when (val sender = action.memberId) {
            is TdApi.MessageSenderUser -> resolveUserName(sender.userId)
            is TdApi.MessageSenderChat -> "Chat ${sender.chatId}"
            else -> "a member"
        }
    val verb =
        when (action.newStatus) {
            is TdApi.ChatMemberStatusBanned -> "banned $target"
            is TdApi.ChatMemberStatusRestricted -> "restricted $target"
            is TdApi.ChatMemberStatusLeft ->
                if (action.oldStatus is TdApi.ChatMemberStatusBanned) {
                    "unbanned $target"
                } else {
                    "removed $target"
                }
            else -> "changed restrictions for $target"
        }
    return ChatEventLogActionFormatter.FormattedAction(
        summary = verb,
        fullDescription = verb.replaceFirstChar { it.uppercaseChar() },
    )
}

private fun formatMemberTagChange(
    action: TdApi.ChatEventMemberTagChanged,
    resolveUserName: (Long) -> String,
): ChatEventLogActionFormatter.FormattedAction {
    val target = resolveUserName(action.userId)
    val newTag = action.newTag.orEmpty()
    val oldTag = action.oldTag.orEmpty()
    val summary =
        if (newTag.isNotBlank()) {
            "changed tag for $target to \"$newTag\""
        } else {
            "cleared tag for $target"
        }
    val full =
        "Changed tag for $target (\"${oldTag.ifBlank { "none" }}\" -> \"${newTag.ifBlank { "none" }}\")"
    return ChatEventLogActionFormatter.FormattedAction(summary, full)
}

private fun formatInfoOrSettingAction(action: TdApi.ChatEventAction): ChatEventLogActionFormatter.FormattedAction? =
    when (action) {
        is TdApi.ChatEventTitleChanged ->
            ChatEventLogActionFormatter.FormattedAction(
                summary = "changed title to \"${truncatePreview(action.newTitle.orEmpty(), 32)}\"",
                fullDescription = "Changed title from \"${action.oldTitle.orEmpty()}\" to \"${action.newTitle.orEmpty()}\"",
            )
        is TdApi.ChatEventDescriptionChanged ->
            ChatEventLogActionFormatter.FormattedAction(
                summary = "changed description",
                fullDescription =
                    "Changed description from \"${action.oldDescription.orEmpty().ifBlank { "(empty)" }}\" " +
                        "to \"${action.newDescription.orEmpty().ifBlank { "(empty)" }}\"",
            )
        is TdApi.ChatEventUsernameChanged ->
            ChatEventLogActionFormatter.FormattedAction(
                summary =
                    if (action.newUsername.isNullOrBlank()) {
                        "removed username"
                    } else {
                        "changed username to @${action.newUsername}"
                    },
                fullDescription =
                    "Changed username from \"${action.oldUsername.orEmpty().ifBlank { "none" }}\" " +
                        "to \"${action.newUsername.orEmpty().ifBlank { "none" }}\"",
            )
        is TdApi.ChatEventPhotoChanged -> {
            val summary = if (action.newPhoto == null) "removed chat photo" else "changed chat photo"
            ChatEventLogActionFormatter.FormattedAction(summary, summary.replaceFirstChar { it.uppercaseChar() })
        }
        is TdApi.ChatEventPermissionsChanged ->
            ChatEventLogActionFormatter.FormattedAction(
                summary = "changed default member permissions",
                fullDescription = "Changed default member permissions",
            )
        is TdApi.ChatEventSlowModeDelayChanged -> {
            val newLabel = SlowModePolicy.label(action.newSlowModeDelay)
            val oldLabel = SlowModePolicy.label(action.oldSlowModeDelay)
            ChatEventLogActionFormatter.FormattedAction(
                summary = "set slow mode to $newLabel",
                fullDescription = "Changed slow mode from $oldLabel to $newLabel",
            )
        }
        is TdApi.ChatEventMessageAutoDeleteTimeChanged ->
            ChatEventLogActionFormatter.FormattedAction(
                summary =
                    if (action.newMessageAutoDeleteTime <= 0) {
                        "disabled auto-delete timer"
                    } else {
                        "set auto-delete timer to ${action.newMessageAutoDeleteTime}s"
                    },
                fullDescription =
                    "Changed auto-delete timer from ${action.oldMessageAutoDeleteTime}s to ${action.newMessageAutoDeleteTime}s",
            )
        else -> formatToggleSettingAction(action)
    }

private fun formatToggleSettingAction(action: TdApi.ChatEventAction): ChatEventLogActionFormatter.FormattedAction? =
    when (action) {
        is TdApi.ChatEventInvitesToggled ->
            toggleAction("member invites", action.canInviteUsers)
        is TdApi.ChatEventSignMessagesToggled ->
            toggleAction("sign messages", action.signMessages)
        is TdApi.ChatEventShowMessageSenderToggled ->
            toggleAction("show message sender", action.showMessageSender)
        is TdApi.ChatEventHasProtectedContentToggled ->
            toggleAction("protected content", action.hasProtectedContent)
        is TdApi.ChatEventHasAggressiveAntiSpamEnabledToggled ->
            toggleAction("aggressive anti-spam", action.hasAggressiveAntiSpamEnabled)
        is TdApi.ChatEventIsAllHistoryAvailableToggled ->
            toggleAction("chat history for new members", action.isAllHistoryAvailable)
        is TdApi.ChatEventAutomaticTranslationToggled ->
            toggleAction("automatic translation", action.hasAutomaticTranslation)
        is TdApi.ChatEventIsForumToggled ->
            toggleAction("forum topics", action.isForum)
        else -> null
    }

private fun formatInviteOrCallAction(action: TdApi.ChatEventAction): ChatEventLogActionFormatter.FormattedAction? =
    when (action) {
        is TdApi.ChatEventInviteLinkEdited -> {
            val name = inviteLinkLabel(action.newInviteLink)
            ChatEventLogActionFormatter.FormattedAction("edited invite link $name", "Edited invite link $name")
        }
        is TdApi.ChatEventInviteLinkRevoked -> {
            val name = inviteLinkLabel(action.inviteLink)
            ChatEventLogActionFormatter.FormattedAction("revoked invite link $name", "Revoked invite link $name")
        }
        is TdApi.ChatEventInviteLinkDeleted -> {
            val name = inviteLinkLabel(action.inviteLink)
            ChatEventLogActionFormatter.FormattedAction("deleted invite link $name", "Deleted invite link $name")
        }
        is TdApi.ChatEventVideoChatCreated ->
            ChatEventLogActionFormatter.FormattedAction("started a video chat", "Started a video chat")
        is TdApi.ChatEventVideoChatEnded ->
            ChatEventLogActionFormatter.FormattedAction("ended the video chat", "Ended the video chat")
        else -> null
    }

private fun formatForumAction(action: TdApi.ChatEventAction): ChatEventLogActionFormatter.FormattedAction? =
    when (action) {
        is TdApi.ChatEventForumTopicCreated -> {
            val name = action.topicInfo?.name.orEmpty().ifBlank { "topic" }
            ChatEventLogActionFormatter.FormattedAction("created topic \"$name\"", "Created forum topic \"$name\"")
        }
        is TdApi.ChatEventForumTopicEdited -> {
            val name = action.newTopicInfo?.name.orEmpty().ifBlank { "topic" }
            ChatEventLogActionFormatter.FormattedAction("edited topic \"$name\"", "Edited forum topic \"$name\"")
        }
        is TdApi.ChatEventForumTopicDeleted -> {
            val name = action.topicInfo?.name.orEmpty().ifBlank { "topic" }
            ChatEventLogActionFormatter.FormattedAction("deleted topic \"$name\"", "Deleted forum topic \"$name\"")
        }
        is TdApi.ChatEventForumTopicPinned -> {
            val name = action.newTopicInfo?.name.orEmpty().ifBlank { "topic" }
            ChatEventLogActionFormatter.FormattedAction("pinned topic \"$name\"", "Pinned forum topic \"$name\"")
        }
        is TdApi.ChatEventForumTopicToggleIsClosed -> {
            val name = action.topicInfo?.name.orEmpty().ifBlank { "topic" }
            val verb = if (action.topicInfo?.isClosed == true) "closed" else "reopened"
            ChatEventLogActionFormatter.FormattedAction("$verb topic \"$name\"", "${verb.replaceFirstChar { it.uppercaseChar() }} forum topic \"$name\"")
        }
        is TdApi.ChatEventForumTopicToggleIsHidden -> {
            val name = action.topicInfo?.name.orEmpty().ifBlank { "topic" }
            val verb = if (action.topicInfo?.isHidden == true) "hid" else "unhid"
            ChatEventLogActionFormatter.FormattedAction("$verb topic \"$name\"", "${verb.replaceFirstChar { it.uppercaseChar() }} forum topic \"$name\"")
        }
        else -> null
    }

private fun toggleAction(
    settingName: String,
    enabled: Boolean,
): ChatEventLogActionFormatter.FormattedAction {
    val state = if (enabled) "enabled" else "disabled"
    return ChatEventLogActionFormatter.FormattedAction(
        summary = "$state $settingName",
        fullDescription = "${state.replaceFirstChar { it.uppercaseChar() }} $settingName",
    )
}

private fun inviteLinkLabel(link: TdApi.ChatInviteLink?): String =
    link?.name?.takeIf { it.isNotBlank() }
        ?: link?.inviteLink?.takeIf { it.isNotBlank() }
        ?: "link"

private fun fallbackAction(action: TdApi.ChatEventAction): ChatEventLogActionFormatter.FormattedAction {
    val rawName =
        action::class.java.simpleName
            .removePrefix("ChatEvent")
            .replace(Regex("([a-z])([A-Z])"), "$1 $2")
            .lowercase(Locale.US)
            .trim()
    val label = if (rawName.isNotEmpty()) rawName else "chat action"
    return ChatEventLogActionFormatter.FormattedAction(
        summary = label,
        fullDescription = label.replaceFirstChar { it.uppercaseChar() },
    )
}

private fun extractMessageText(message: TdApi.Message?): String {
    val content = message?.content ?: return ""
    return when (content) {
        is TdApi.MessageText -> content.text?.text.orEmpty()
        is TdApi.MessagePhoto -> formatMediaCaption("[Photo]", content.caption?.text)
        is TdApi.MessageVideo -> formatMediaCaption("[Video]", content.caption?.text)
        is TdApi.MessageDocument -> formatMediaCaption("[Document]", content.caption?.text)
        is TdApi.MessageAudio -> formatMediaCaption("[Audio]", content.caption?.text)
        is TdApi.MessageVoiceNote -> formatMediaCaption("[Voice message]", content.caption?.text)
        is TdApi.MessageAnimation -> formatMediaCaption("[GIF]", content.caption?.text)
        is TdApi.MessageVideoNote -> "[Video note]"
        is TdApi.MessageSticker -> "[Sticker]"
        is TdApi.MessagePoll -> {
            val question = content.poll?.question?.text.orEmpty()
            if (question.isNotBlank()) "[Poll] $question" else "[Poll]"
        }
        else -> "[Message]"
    }
}

private fun formatMediaCaption(
    prefix: String,
    caption: String?,
): String {
    val trimmed = caption.orEmpty().trim()
    return if (trimmed.isNotEmpty()) "$prefix $trimmed" else prefix
}

private fun truncatePreview(
    text: String,
    maxLength: Int = ChatEventLogPolicy.MAX_PREVIEW_LENGTH,
): String {
    val singleLine = text.replace(Regex("\\s+"), " ").trim()
    if (singleLine.length <= maxLength) return singleLine
    return singleLine.take((maxLength - 3).coerceAtLeast(1)).trimEnd() + "..."
}
