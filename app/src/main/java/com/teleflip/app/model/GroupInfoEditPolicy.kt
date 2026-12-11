package com.teleflip.app.model

/**
 * Group/channel info editing (parity queue C1: slice 1 title and
 * description, slice 2 chat photo; member permissions later).
 *
 * TDLib `SetChatTitle` / `SetChatDescription` need the change-info
 * right: the creator always has it, an administrator needs
 * `canChangeInfo` in their rights, and an ordinary member can edit
 * only when the chat's member permissions allow changing info
 * (the basic-group default). Checking before offering the editor
 * keeps Joe out of a T9 typing session that can only fail.
 */
object GroupInfoEditPolicy {
    /** Telegram caps group/channel titles at 255 characters. */
    const val MAX_TITLE_LENGTH = 255

    /** Telegram caps group/channel descriptions at 255 characters. */
    const val MAX_DESCRIPTION_LENGTH = 255

    /** Joe's own standing in the chat, as TDLib reports it. */
    enum class SelfStatus { CREATOR, ADMINISTRATOR, MEMBER, OTHER }

    /** Current editable info plus whether Joe may change it. */
    data class Info(
        val title: String,
        val description: String,
        val canEdit: Boolean,
        val hasPhoto: Boolean = false,
    )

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

    /** Trimmed title, or null when it cannot be sent. */
    fun cleanTitle(raw: String): String? = raw.trim().takeIf { it.isNotEmpty() && it.length <= MAX_TITLE_LENGTH }

    /** Trimmed description (empty clears it), or null when too long. */
    fun cleanDescription(raw: String): String? = raw.trim().takeIf { it.length <= MAX_DESCRIPTION_LENGTH }

    /** Photo row: setting a first photo reads differently from replacing one. */
    fun photoMenuLabel(hasPhoto: Boolean): String = if (hasPhoto) "🖼️ Change Photo..." else "🖼️ Set Photo..."

    /** Attach-menu row naming the chat kind Joe is looking at. */
    fun menuLabel(isChannel: Boolean): String = if (isChannel) "✏️ Edit Channel Info..." else "✏️ Edit Group Info..."
}
