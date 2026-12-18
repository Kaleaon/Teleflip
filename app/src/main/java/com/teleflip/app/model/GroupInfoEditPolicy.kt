package com.teleflip.app.model

/**
 * Group/channel info editing (parity queue C1: slice 1 title and
 * description, slice 2 chat photo, slice 3 member permissions,
 * slice 4 slow mode).
 *
 * TDLib `SetChatTitle` / `SetChatDescription` / `SetChatPhoto` need
 * the change-info right: the creator always has it, an administrator
 * needs `canChangeInfo` in their rights, and an ordinary member can
 * edit only when the chat's member permissions allow changing info
 * (the basic-group default). `SetChatPermissions` is a different
 * right: the creator, or an administrator with `canRestrictMembers`,
 * and it does not apply to channels, where subscribers cannot post
 * at all. `SetChatSlowModeDelay` needs that same restrict-members
 * right and exists only on supergroups (not basic groups, not
 * channels); Telegram accepts only the fixed delay steps in
 * [SlowModePolicy.DELAYS]. Checking before offering the editor keeps
 * Joe out of a T9 typing session (or a toggle) that can only fail.
 */
object GroupInfoEditPolicy {
    /** Telegram caps group/channel titles at 255 characters. */
    const val MAX_TITLE_LENGTH = 255

    /** Telegram caps group/channel descriptions at 255 characters. */
    const val MAX_DESCRIPTION_LENGTH = 255

    /** Joe's own standing in the chat, as TDLib reports it. */
    enum class SelfStatus { CREATOR, ADMINISTRATOR, MEMBER, OTHER }

    /** One member permission, in the order the toggle menu shows it. */
    enum class PermissionKey(val label: String) {
        SEND_MESSAGES("Send messages"),
        SEND_AUDIOS("Send music/audio"),
        SEND_DOCUMENTS("Send files"),
        SEND_PHOTOS("Send photos"),
        SEND_VIDEOS("Send videos"),
        SEND_VIDEO_NOTES("Send video notes"),
        SEND_VOICE_NOTES("Send voice notes"),
        SEND_POLLS("Send polls"),
        SEND_OTHER("Send stickers/GIFs/games"),
        ADD_LINK_PREVIEWS("Add link previews"),
        REACT("React to messages"),
        EDIT_TAG("Edit own tag"),
        CHANGE_INFO("Change group info"),
        INVITE_USERS("Invite users"),
        PIN_MESSAGES("Pin messages"),
        CREATE_TOPICS("Create topics"),
    }

    /**
     * The chat's member permissions: one flag per [PermissionKey],
     * in enum order, mirroring TDLib `ChatPermissions` field for
     * field so a toggle can be sent back without resetting the
     * permissions Joe did not touch.
     */
    data class MemberPermissions(val allowed: List<Boolean>) {
        init {
            require(allowed.size == PermissionKey.values().size) {
                "MemberPermissions needs one flag per PermissionKey"
            }
        }

        fun isAllowed(key: PermissionKey): Boolean = allowed[key.ordinal]

        /** Copy with exactly one permission flipped to [value]. */
        fun withPermission(
            key: PermissionKey,
            value: Boolean,
        ): MemberPermissions =
            copy(
                allowed =
                    allowed.mapIndexed { index, current ->
                        if (index == key.ordinal) value else current
                    },
            )
    }

    /** Current editable info plus whether Joe may change it. */
    @Suppress("LongParameterList")
    data class Info(
        val title: String,
        val description: String,
        val canEdit: Boolean,
        val hasPhoto: Boolean = false,
        val canManagePermissions: Boolean = false,
        val permissions: MemberPermissions? = null,
        val canSetSlowMode: Boolean = false,
        /** Current delay in seconds; null when not a supergroup. */
        val slowModeDelay: Int? = null,
        val canSetPaidMessages: Boolean = false,
        /** Current paid-message price in Stars; null when not a supergroup/channel. */
        val paidMessageStarCount: Long? = null,
        val isChannel: Boolean = false,
        val canManageGroupSettings: Boolean = false,
        val canToggleAutomaticTranslation: Boolean = false,
        /** Current automatic translation setting; null when not a channel. */
        val hasAutomaticTranslation: Boolean? = null,
    ) {
        val hasAnyEditableControl: Boolean
            get() =
                listOf(
                    canEdit,
                    canManagePermissions,
                    canSetSlowMode,
                    canSetPaidMessages,
                    canManageGroupSettings,
                    canToggleAutomaticTranslation,
                ).any { it }
    }

    fun canEdit(
        status: SelfStatus,
        adminCanChangeInfo: Boolean,
        memberCanChangeInfo: Boolean,
    ): Boolean =
        when (status) {
            SelfStatus.CREATOR -> true
            SelfStatus.ADMINISTRATOR -> adminCanChangeInfo
            SelfStatus.MEMBER -> memberCanChangeInfo
            SelfStatus.OTHER -> false
        }

    /** Member permissions need the restrict-members right; never on channels. */
    fun canManagePermissions(
        status: SelfStatus,
        adminCanRestrictMembers: Boolean,
        isChannel: Boolean,
    ): Boolean {
        if (isChannel) return false
        return when (status) {
            SelfStatus.CREATOR -> true
            SelfStatus.ADMINISTRATOR -> adminCanRestrictMembers
            SelfStatus.MEMBER, SelfStatus.OTHER -> false
        }
    }

    /** Toggle row: current state first, so the flip is predictable. */
    fun permissionMenuLabel(
        key: PermissionKey,
        allowed: Boolean,
    ): String = "${if (allowed) "✅" else "🚫"} ${key.label}"

    /** Trimmed title, or null when it cannot be sent. */
    fun cleanTitle(raw: String): String? = raw.trim().takeIf { it.isNotEmpty() && it.length <= MAX_TITLE_LENGTH }

    /** Trimmed description (empty clears it), or null when too long. */
    fun cleanDescription(raw: String): String? = raw.trim().takeIf { it.length <= MAX_DESCRIPTION_LENGTH }

    /** Channel auto-translation needs the change-info right and applies only to channels. */
    fun canToggleAutomaticTranslation(
        status: SelfStatus,
        adminCanChangeInfo: Boolean,
        isChannel: Boolean,
    ): Boolean {
        if (!isChannel) return false
        return when (status) {
            SelfStatus.CREATOR -> true
            SelfStatus.ADMINISTRATOR -> adminCanChangeInfo
            SelfStatus.MEMBER, SelfStatus.OTHER -> false
        }
    }

    /** Edit-info row naming the current channel auto-translation state. */
    fun automaticTranslationMenuLabel(enabled: Boolean): String = if (enabled) "🌐 Auto-Translate Channel: ON" else "🌐 Auto-Translate Channel: OFF"

    /** Photo row: setting a first photo reads differently from replacing one. */
    fun photoMenuLabel(hasPhoto: Boolean): String = if (hasPhoto) "🖼️ Change Photo..." else "🖼️ Set Photo..."

    /** Attach-menu row naming the chat kind Joe is looking at. */
    fun menuLabel(isChannel: Boolean): String = if (isChannel) "✏️ Edit Channel Info..." else "✏️ Edit Group Info..."
}

/**
 * Slow mode (C1 slice 4): the fixed Telegram delay steps and who
 * may set them. Kept apart from [GroupInfoEditPolicy] so neither
 * object outgrows its function budget.
 */
object SlowModePolicy {
    /** The only slow-mode delays Telegram accepts, in seconds. */
    val DELAYS: List<Int> = listOf(0, 10, 30, 60, 300, 900, 3600)

    /**
     * Slow mode needs the restrict-members right, and only a
     * supergroup (never a basic group or a channel) has it.
     */
    fun canSet(
        status: GroupInfoEditPolicy.SelfStatus,
        adminCanRestrictMembers: Boolean,
        isSupergroup: Boolean,
    ): Boolean {
        if (!isSupergroup) return false
        return when (status) {
            GroupInfoEditPolicy.SelfStatus.CREATOR -> true
            GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR -> adminCanRestrictMembers
            GroupInfoEditPolicy.SelfStatus.MEMBER, GroupInfoEditPolicy.SelfStatus.OTHER -> false
        }
    }

    /** One delay step in words; unknown values still read sanely. */
    fun label(delaySeconds: Int): String =
        when {
            delaySeconds <= 0 -> "Off"
            delaySeconds < 60 -> "$delaySeconds seconds"
            delaySeconds == 60 -> "1 minute"
            delaySeconds < 3600 -> "${delaySeconds / 60} minutes"
            delaySeconds == 3600 -> "1 hour"
            else -> "${delaySeconds / 3600} hours"
        }

    /** Delay row: the step in force is marked, so picking is safe. */
    fun menuLabel(
        delaySeconds: Int,
        currentDelaySeconds: Int,
    ): String {
        val marker = if (delaySeconds == currentDelaySeconds) "✅" else "🐢"
        return "$marker ${label(delaySeconds)}"
    }

    /** Edit-info row naming the delay already in force. */
    fun rowLabel(currentDelaySeconds: Int): String = "🐢 Slow Mode (${label(currentDelaySeconds)})..."
}
