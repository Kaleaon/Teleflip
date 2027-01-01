package com.teleflip.app.model

private fun hasChangeInfoRight(
    status: GroupInfoEditPolicy.SelfStatus,
    adminCanChangeInfo: Boolean,
): Boolean =
    when (status) {
        GroupInfoEditPolicy.SelfStatus.CREATOR -> true
        GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR -> adminCanChangeInfo
        GroupInfoEditPolicy.SelfStatus.MEMBER,
        GroupInfoEditPolicy.SelfStatus.OTHER,
        -> false
    }

/**
 * Policy, state model, and validation for the dedicated Group / Channel
 * Settings submenu.
 *
 * Covers the seven Telegram admin settings backed by TDLib:
 * public username, content protection, new-member history visibility,
 * channel post signatures, linked discussion group, Topics mode, and
 * allowed reactions. Row labels live in [GroupSettingsLabels] so
 * neither object exceeds Detekt's function budget.
 */
object GroupSettingsPolicy {
    const val MIN_USERNAME_LENGTH = 5
    const val MAX_USERNAME_LENGTH = 32
    const val DEFAULT_MAX_REACTION_COUNT = 11

    private val USERNAME_REGEX = Regex("^[A-Za-z][A-Za-z0-9_]{3,30}[A-Za-z0-9]$")

    /** Standard Telegram reaction set offered in the keypad picker. */
    val STANDARD_REACTION_EMOJIS: List<String> =
        listOf(
            "👍",
            "👎",
            "❤️",
            "🔥",
            "🥰",
            "👏",
            "😁",
            "🤔",
            "🤯",
            "😱",
            "🎉",
            "🤩",
            "😢",
            "🙏",
            "👌",
            "💯",
        )

    /** Preset emojis pre-selected when switching into Limited mode from scratch. */
    val DEFAULT_LIMITED_EMOJIS: List<String> = listOf("👍", "❤️", "🔥")

    /**
     * Allowed-reaction modes aligned with [AvailableReactionsLabel] state codes
     * (`0` = All, `1` = Limited, `2` = Off).
     */
    enum class ReactionMode(val stateCode: Int, val label: String) {
        ALL(0, "All"),
        LIMITED(1, "Limited"),
        OFF(2, "Off"),
    }

    /** Eligible supergroup returned by TDLib `GetSuitableDiscussionChats`. */
    data class DiscussionChatOption(
        val chatId: Long,
        val title: String,
    )

    /** Boolean settings snapshot loaded from TDLib chat/supergroup state. */
    data class Flags(
        val hasProtectedContent: Boolean = false,
        val isAllHistoryAvailable: Boolean = false,
        val signMessages: Boolean = false,
        val showMessageSender: Boolean = false,
        val isForum: Boolean = false,
        val hasForumTabs: Boolean = false,
        val hasForumSidebar: Boolean = false,
        val hasAggressiveAntiSpamEnabled: Boolean = false,
        val hasHiddenMembers: Boolean = false,
    )

    /** Linked discussion group summary for a channel. */
    data class LinkedChat(
        val chatId: Long = 0L,
        val title: String? = null,
    ) {
        val isLinked: Boolean get() = chatId != 0L
    }

    /** Allowed-reactions state loaded from `TdApi.Chat.availableReactions`. */
    data class ReactionSettings(
        val mode: ReactionMode = ReactionMode.ALL,
        val selectedEmojis: List<String> = emptyList(),
        val maxReactionCount: Int = DEFAULT_MAX_REACTION_COUNT,
    ) {
        fun emojiToggleLabel(
            emoji: String,
            selected: Boolean,
        ): String = "${if (selected) "✅" else "⬜"} $emoji"
    }

    /** Direct messages configuration for a broadcast channel. */
    data class DirectMessagesSettings(
        val isEnabled: Boolean = false,
        val paidMessageStarCount: Long = 0L,
        val directMessagesChatId: Long = 0L,
    )

    /** Per-setting eligibility & permission flags for the signed-in user. */
    data class Capabilities(
        val canEditUsername: Boolean = false,
        val canToggleProtectedContent: Boolean = false,
        val canToggleHistory: Boolean = false,
        val canToggleSignMessages: Boolean = false,
        val canManageDiscussionGroup: Boolean = false,
        val canManageDirectMessages: Boolean = false,
        val canToggleTopics: Boolean = false,
        val canToggleAggressiveAntiSpam: Boolean = false,
        val canHideMembers: Boolean = false,
        val canManageReactions: Boolean = false,
    ) {
        val hasAnySetting: Boolean
            get() =
                canEditUsername ||
                    canToggleProtectedContent ||
                    canToggleHistory ||
                    canToggleSignMessages ||
                    canManageDiscussionGroup ||
                    canManageDirectMessages ||
                    canToggleTopics ||
                    canToggleAggressiveAntiSpam ||
                    canHideMembers ||
                    canManageReactions
    }

    /** Server-confirmed settings state for the Group / Channel Settings submenu. */
    data class Settings(
        val chatId: Long,
        val title: String,
        val supergroupId: Long? = null,
        val isChannel: Boolean = false,
        val username: String = "",
        val flags: Flags = Flags(),
        val linkedChat: LinkedChat = LinkedChat(),
        val directMessages: DirectMessagesSettings = DirectMessagesSettings(),
        val reactions: ReactionSettings = ReactionSettings(),
        val capabilities: Capabilities = Capabilities(),
    ) {
        val isSupergroup: Boolean get() = supergroupId != null
    }

    /** Public username requires owner permission on a supergroup or channel. */
    fun canEditUsername(
        status: GroupInfoEditPolicy.SelfStatus,
        isSupergroup: Boolean,
    ): Boolean = isSupergroup && status == GroupInfoEditPolicy.SelfStatus.CREATOR

    /** Content protection requires owner permission on any group or channel. */
    fun canToggleProtectedContent(status: GroupInfoEditPolicy.SelfStatus): Boolean = status == GroupInfoEditPolicy.SelfStatus.CREATOR

    /** New-member history visibility applies to non-channel supergroups with change-info. */
    fun canToggleHistory(
        status: GroupInfoEditPolicy.SelfStatus,
        adminCanChangeInfo: Boolean,
        isSupergroup: Boolean,
        isChannel: Boolean,
    ): Boolean = isSupergroup && !isChannel && hasChangeInfoRight(status, adminCanChangeInfo)

    /** Post signatures apply to channels with change-info permission. */
    fun canToggleSignMessages(
        status: GroupInfoEditPolicy.SelfStatus,
        adminCanChangeInfo: Boolean,
        isChannel: Boolean,
    ): Boolean = isChannel && hasChangeInfoRight(status, adminCanChangeInfo)

    /** Discussion group linking applies to channels with change-info permission. */
    fun canManageDiscussionGroup(
        status: GroupInfoEditPolicy.SelfStatus,
        adminCanChangeInfo: Boolean,
        isChannel: Boolean,
    ): Boolean = isChannel && hasChangeInfoRight(status, adminCanChangeInfo)

    /** Topics mode requires owner permission on a non-channel supergroup. */
    fun canToggleTopics(
        status: GroupInfoEditPolicy.SelfStatus,
        isSupergroup: Boolean,
        isChannel: Boolean,
    ): Boolean = isSupergroup && !isChannel && status == GroupInfoEditPolicy.SelfStatus.CREATOR

    /** Allowed reactions require change-info permission on any group or channel. */
    fun canManageReactions(
        status: GroupInfoEditPolicy.SelfStatus,
        adminCanChangeInfo: Boolean,
    ): Boolean = hasChangeInfoRight(status, adminCanChangeInfo)

    /** Compute all capability flags for a chat and role. */
    fun capabilitiesFor(
        status: GroupInfoEditPolicy.SelfStatus,
        adminCanChangeInfo: Boolean,
        isSupergroup: Boolean,
        isChannel: Boolean,
        adminCanManageDirectMessages: Boolean = false,
        canToggleAggressiveAntiSpam: Boolean = false,
        canHideMembers: Boolean = false,
    ): Capabilities =
        Capabilities(
            canEditUsername = canEditUsername(status, isSupergroup),
            canToggleProtectedContent = canToggleProtectedContent(status),
            canToggleHistory = canToggleHistory(status, adminCanChangeInfo, isSupergroup, isChannel),
            canToggleSignMessages = canToggleSignMessages(status, adminCanChangeInfo, isChannel),
            canManageDiscussionGroup = canManageDiscussionGroup(status, adminCanChangeInfo, isChannel),
            canManageDirectMessages =
                DirectMessagesPolicy.canManageDirectMessages(
                    status = status,
                    adminCanChangeInfo = adminCanChangeInfo,
                    adminCanManageDirectMessages = adminCanManageDirectMessages,
                    isChannel = isChannel,
                ),
            canToggleTopics = canToggleTopics(status, isSupergroup, isChannel),
            canToggleAggressiveAntiSpam = isSupergroup && !isChannel && canToggleAggressiveAntiSpam,
            canHideMembers = isSupergroup && !isChannel && canHideMembers,
            canManageReactions = canManageReactions(status, adminCanChangeInfo),
        )

    /** True when the user can change at least one advanced setting. */
    fun canOpenSettings(
        status: GroupInfoEditPolicy.SelfStatus,
        adminCanChangeInfo: Boolean,
        isSupergroup: Boolean,
        isChannel: Boolean,
        adminCanManageDirectMessages: Boolean = false,
        canToggleAggressiveAntiSpam: Boolean = false,
        canHideMembers: Boolean = false,
    ): Boolean =
        capabilitiesFor(
            status = status,
            adminCanChangeInfo = adminCanChangeInfo,
            isSupergroup = isSupergroup,
            isChannel = isChannel,
            adminCanManageDirectMessages = adminCanManageDirectMessages,
            canToggleAggressiveAntiSpam = canToggleAggressiveAntiSpam,
            canHideMembers = canHideMembers,
        ).hasAnySetting

    /**
     * Normalizes a public username input.
     * - Empty / blank input returns `""` (clears the public username).
     * - Leading `@` is stripped.
     * - Non-empty handles must be 5–32 ASCII letters, digits, or `_`,
     *   starting with a letter, ending with a letter or digit, and
     *   without consecutive underscores.
     * - Returns `null` when invalid.
     */
    fun cleanUsername(raw: String): String? {
        val trimmed = raw.trim().removePrefix("@").trim()
        if (trimmed.isEmpty()) return ""
        if (trimmed.length !in MIN_USERNAME_LENGTH..MAX_USERNAME_LENGTH) return null
        if (trimmed.contains("__")) return null
        return trimmed.takeIf { USERNAME_REGEX.matches(it) }
    }
}

/**
 * Keypad menu titles and row labels for [GroupSettingsPolicy], kept
 * apart so neither object exceeds Detekt's per-object function limit.
 */
@Suppress("TooManyFunctions")
object GroupSettingsLabels {
    /** Entry row in Edit Info menu. */
    fun entryRowLabel(isChannel: Boolean): String = if (isChannel) "⚙️ Channel Settings..." else "⚙️ Group Settings..."

    /** Submenu dialog title matching the approved design. */
    fun submenuTitle(
        title: String,
        isChannel: Boolean,
    ): String = if (isChannel) "Channel Settings: $title" else "Group Settings: $title"

    fun usernameRowLabel(username: String): String {
        val clean = username.trim().removePrefix("@")
        return if (clean.isEmpty()) "Public Username (Private)" else "Public Username (@$clean)"
    }

    fun protectedContentRowLabel(enabled: Boolean): String = "Protect Content: ${if (enabled) "On" else "Off"}"

    fun historyVisibilityRowLabel(isAllHistoryAvailable: Boolean): String = "Chat History: ${if (isAllHistoryAvailable) "Visible" else "Hidden"}"

    fun signMessagesRowLabel(enabled: Boolean): String = "Sign Messages: ${if (enabled) "On" else "Off"}"

    fun linkedDiscussionRowLabel(
        linkedChatId: Long,
        linkedChatTitle: String?,
    ): String {
        if (linkedChatId == 0L) return "Linked Discussion Group: None"
        val cleanTitle = linkedChatTitle?.trim().orEmpty()
        return if (cleanTitle.isNotEmpty()) {
            "Linked Discussion Group: $cleanTitle"
        } else {
            "Linked Discussion Group: Linked"
        }
    }

    fun topicsModeRowLabel(isForum: Boolean): String = "Topics Mode: ${if (isForum) "On" else "Off"}"

    fun aggressiveAntiSpamRowLabel(enabled: Boolean): String = "Aggressive Anti-Spam: ${if (enabled) "On" else "Off"}"

    fun hideMembersRowLabel(enabled: Boolean): String = "Hide Members: ${if (enabled) "On" else "Off"}"

    fun allowedReactionsRowLabel(mode: GroupSettingsPolicy.ReactionMode): String = "Allowed Reactions: ${mode.label}"

    fun reactionModeMenuLabel(
        mode: GroupSettingsPolicy.ReactionMode,
        currentMode: GroupSettingsPolicy.ReactionMode,
    ): String {
        val marker = if (mode == currentMode) "✅" else "○"
        val description =
            when (mode) {
                GroupSettingsPolicy.ReactionMode.ALL -> "All reactions"
                GroupSettingsPolicy.ReactionMode.LIMITED -> "Selected reactions..."
                GroupSettingsPolicy.ReactionMode.OFF -> "Off (No reactions)"
            }
        return "$marker $description"
    }
}
