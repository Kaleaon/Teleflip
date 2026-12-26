package com.teleflip.app.model

import java.util.Locale

/**
 * A titled group of plain-language chat details shown in `ChatDetailsDialog`.
 */
data class ProfileDetailSection(
    val title: String,
    val items: List<String>,
)

internal const val MAX_PROFILE_HIGHLIGHTS = 3

internal fun buildProfileHighlights(chat: ChatModel): List<String> =
    buildList {
        addSafetyHighlights(chat, this)
        addAccountHighlights(chat, this)
        addStatusHighlights(chat, this)
    }.take(MAX_PROFILE_HIGHLIGHTS)

internal fun buildGroupedProfileDetails(chat: ChatModel): List<ProfileDetailSection> =
    listOf(
        ProfileDetailSection("Safety & Status", buildSafetyAndStatusDetails(chat)),
        ProfileDetailSection("Capabilities", buildCapabilityDetails(chat)),
        ProfileDetailSection("Business & Bot", buildBusinessAndBotDetails(chat)),
        ProfileDetailSection("Privacy", buildPrivacyDetails(chat)),
    ).filter { it.items.isNotEmpty() }

internal fun formatGroupedDetailsForCopy(
    chat: ChatModel,
    sections: List<ProfileDetailSection> = buildGroupedProfileDetails(chat),
): String {
    if (sections.isEmpty()) return ""
    return sections.joinToString(separator = "\n\n") { section ->
        val lines = section.items.joinToString(separator = "\n") { "• $it" }
        "${section.title}\n$lines"
    }
}

private fun addSafetyHighlights(
    chat: ChatModel,
    out: MutableList<String>,
) {
    when (chat.verificationWarningState) {
        1 -> out.add("Scam warning")
        2 -> out.add("Fake account warning")
    }
    when (chat.restrictionState) {
        1 -> out.add("Restricted chat")
        2 -> out.add("Sensitive content")
    }
    if (chat.paidMessageStarCount > 0L) {
        out.add("Paid messages (${chat.paidMessageStarCount}★/msg)")
    }
}

private fun addAccountHighlights(
    chat: ChatModel,
    out: MutableList<String>,
) {
    if (chat.isDeletedAccount) out.add("Deleted account")
    if (chat.isInaccessibleUser) out.add("Account unavailable")
    when (chat.blockListState) {
        BlockedChatLabel.MAIN -> out.add("Blocked")
        BlockedChatLabel.STORIES -> out.add("Stories blocked")
    }
}

private fun addStatusHighlights(
    chat: ChatModel,
    out: MutableList<String>,
) {
    if (chat.isVerified) out.add("Verified")
    if (chat.isSupport) out.add("Official Telegram support")
    if (chat.isSecretChat) out.add("End-to-end encrypted")
    if (chat.hasProtectedContent) out.add("Content saving disabled")
    if (chat.isReadOnlyGroup) out.add("Read-only")
    if (chat.isSlowModeEnabled) out.add("Slow mode enabled")
    if (chat.chatType == ChatType.BOT && chat.botActiveUserCount > 0) {
        out.add("${formatCompactCount(chat.botActiveUserCount)} monthly users")
    }
}

private fun buildSafetyAndStatusDetails(chat: ChatModel): List<String> =
    buildList {
        addSafetyHighlights(chat, this)
        addAccountHighlights(chat, this)
        if (chat.incomingPaidMessageStarCount > 0L) {
            add("Incoming paid messages (${chat.incomingPaidMessageStarCount}★/msg)")
        }
        if (chat.isVerified) add("Verified by Telegram")
        if (chat.isSupport) add("Official Telegram support")
        if (chat.isSecretChat) {
            add(secretChatPlainStatus(chat.secretChatState))
        }
        if (chat.hasProtectedContent) add("Saving and forwarding disabled")
        if (chat.restrictsNewChats) add("Restricts new chats from non-contacts")
        if (chat.hasScheduledMessages) add("Has scheduled messages")
        if (chat.defaultDisableNotification) add("Messages sent silently by default")
        if (chat.isTranslatable) add("Chat translation available")
        if (chat.hasAutomaticTranslation) add("Automatic translation enabled")
        if (chat.unreadMentionCount > 0) add("${chat.unreadMentionCount} unread mentions")
        if (chat.pendingJoinRequestCount > 0) add("${chat.pendingJoinRequestCount} pending join requests")
    }

private fun buildCapabilityDetails(chat: ChatModel): List<String> =
    buildList {
        addGroupCountsAndRole(chat, this)
        addGroupRestrictions(chat, this)
        addGroupFeatures(chat, this)
    }

private fun addGroupCountsAndRole(
    chat: ChatModel,
    out: MutableList<String>,
) {
    if (chat.memberCount > 0) out.add("${formatCompactCount(chat.memberCount)} members")
    if (chat.onlineMemberCount > 0) out.add("${formatCompactCount(chat.onlineMemberCount)} online")
    if (chat.administratorCount > 0) out.add("${chat.administratorCount} admins")
    if (chat.restrictedCount > 0) out.add("${chat.restrictedCount} restricted members")
    if (chat.bannedCount > 0) out.add("${chat.bannedCount} banned members")
    if (chat.boostLevel > 0) out.add("Boost level ${chat.boostLevel}")
    if (chat.myBoostCount > 0) out.add("Boosted by you (${chat.myBoostCount})")
    MyRoleLabel.contentDescription(chat.myRoleState)?.let { out.add(sentenceCase(it)) }
}

private fun addGroupRestrictions(
    chat: ChatModel,
    out: MutableList<String>,
) {
    if (chat.joinByRequest) out.add("Approval required to join")
    if (chat.joinToSendMessages) out.add("Join required to send messages")
    if (chat.isSlowModeEnabled) out.add("Slow mode enabled")
    if (chat.isReadOnlyGroup) out.add("Read-only group")
    if (chat.isTextOnlyGroup) out.add("Text messages only")
    if (chat.isReactionsOffGroup) out.add("Reactions disabled")
    if (chat.isLinkPreviewsOffGroup) out.add("Link previews disabled")
    if (chat.isPollsOffGroup) out.add("Polls disabled")
}

private fun addGroupFeatures(
    chat: ChatModel,
    out: MutableList<String>,
) {
    if (chat.hasLinkedChat) out.add("Linked discussion chat")
    if (chat.signMessages) out.add("Posts signed by admins")
    if (chat.hasHiddenMembers) out.add("Member list hidden")
    if (chat.hasAggressiveAntiSpamEnabled) out.add("Aggressive anti-spam enabled")
    if (chat.viewAsTopics || chat.hasForumTabs) out.add("Forum topics enabled")
    if (chat.historyVisibleToNewMembers) out.add("Chat history visible to new members")
    if (chat.hasPrimaryInviteLink) out.add("Has invite link")
    if (chat.canGetStatistics) out.add("Statistics available")
}

private fun buildBusinessAndBotDetails(chat: ChatModel): List<String> =
    buildList {
        addBotDetails(chat, this)
        addBusinessDetails(chat, this)
    }

private fun addBotDetails(
    chat: ChatModel,
    out: MutableList<String>,
) {
    if (chat.isBot || chat.chatType == ChatType.BOT) out.add("Bot account")
    if (chat.botActiveUserCount > 0) {
        out.add("${formatCompactCount(chat.botActiveUserCount)} monthly active users")
    }
    if (chat.botCommandCount > 0) {
        val noun = if (chat.botCommandCount == 1) "command" else "commands"
        out.add("${chat.botCommandCount} bot $noun")
    }
    if (chat.botCanJoinGroups) out.add("Can be added to groups")
    if (chat.botReadsAllGroupMessages) out.add("Can read all group messages")
    if (chat.botCanJoinAttachmentMenu) out.add("Supports attachment menu")
    if (chat.botHasMenuButton) out.add("Has custom menu button")
    if (chat.botHasTopics) out.add("Supports bot topics")
    if (chat.botConnectsToBusiness) out.add("Supports Telegram Business")
    if (chat.botVerified) out.add("Third-party verified")
    val verifyDesc = chat.botVerificationDescription.trim()
    if (verifyDesc.isNotEmpty()) out.add(verifyDesc)
}

private fun addBusinessDetails(
    chat: ChatModel,
    out: MutableList<String>,
) {
    if (chat.hasBusinessInfo) out.add("Business account")
    val startTitle = chat.businessStartPageTitle.trim()
    if (startTitle.isNotEmpty()) out.add("Start page: $startTitle")
    if (chat.hasBusinessOpeningHours) {
        val tz = chat.businessOpeningHoursTimeZoneId.trim()
        if (tz.isNotEmpty()) {
            out.add("Business hours ($tz)")
        } else {
            out.add("Business hours listed")
        }
    }
    if (chat.hasBusinessLocation) out.add("Business location listed")
}

private fun buildPrivacyDetails(chat: ChatModel): List<String> =
    buildList {
        val username = chat.publicUsername.trim().removePrefix("@")
        if (username.isNotEmpty()) outAdd(this, "Public username: @$username")
        val lang = chat.userLanguageCode.trim()
        if (lang.isNotEmpty()) outAdd(this, "Language: ${lang.uppercase(Locale.US)}")
        if (chat.isMutualContact) {
            add("Mutual contact")
        } else if (chat.isContact) {
            add("In your contacts")
        }
        if (chat.isCloseFriend) add("Close friend")
        if (chat.groupInCommonCount > 0) {
            val noun = if (chat.groupInCommonCount == 1) "group" else "groups"
            add("${chat.groupInCommonCount} $noun in common")
        }
        addCallAndNotificationPrivacy(chat, this)
    }

private fun addCallAndNotificationPrivacy(
    chat: ChatModel,
    out: MutableList<String>,
) {
    if (chat.voiceNotesRestricted) out.add("Voice messages restricted")
    if (chat.privateForwards) out.add("Forwarded messages hide account link")
    if (chat.privateCalls) out.add("Calls restricted by privacy settings")
    if (chat.cannotBeCalled && !chat.isBot) out.add("Voice calls disabled")
    if (chat.noVideoCalls && !chat.isBot && !chat.cannotBeCalled) out.add("Video calls disabled")
    if (chat.mentionAlertsOff) out.add("Mention notifications off")
    if (chat.pinnedAlertsOff) out.add("Pinned message notifications off")
    if (chat.storiesMuted) out.add("Stories muted")
    if (chat.previewHidden) out.add("Message previews hidden")
    if (chat.cannotBeReported) out.add("Cannot be reported")
}

private fun outAdd(
    list: MutableList<String>,
    value: String,
) {
    if (value.isNotBlank()) list.add(value)
}

private fun secretChatPlainStatus(secretChatState: Int): String =
    when (secretChatState) {
        1 -> "End-to-end encrypted (pending acceptance)"
        2 -> "End-to-end encrypted (closed)"
        else -> "End-to-end encrypted"
    }

private fun sentenceCase(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ""
    return trimmed.replaceFirstChar { it.titlecase(Locale.US) }
}

private fun formatCompactCount(count: Int): String =
    when {
        count >= 1_000_000 -> {
            val formatted = String.format(Locale.US, "%.1f", count / 1_000_000.0).removeSuffix(".0")
            "${formatted}M"
        }
        count >= 1_000 -> {
            val thousands = count / 1_000
            val remainder = (count % 1_000) / 100
            if (remainder == 0 || thousands >= 10) "${thousands}K" else "$thousands.${remainder}K"
        }
        else -> count.toString()
    }
