package com.teleflip.app.model

/**
 * Granular administrator rights and custom-title policy for supergroups
 * and channels.
 *
 * Rights granted to another administrator are always clamped to the rights
 * held by the promoting user and restricted to flags valid for the chat
 * kind (supergroup vs broadcast channel).
 */
object AdminRightsPolicy {
    /** Telegram caps custom admin titles / member tags at 16 characters. */
    const val MAX_CUSTOM_TITLE_LENGTH = 16

    /**
     * One administrator right in `TdApi.ChatAdministratorRights`, in enum
     * order. `groupOnly` flags are excluded in channels; `channelOnly`
     * flags are excluded in supergroups.
     */
    enum class AdminRightKey(
        val label: String,
        val groupOnly: Boolean = false,
        val channelOnly: Boolean = false,
    ) {
        MANAGE_CHAT("Manage chat"),
        CHANGE_INFO("Change info"),
        POST_MESSAGES("Post messages", channelOnly = true),
        EDIT_MESSAGES("Edit messages", channelOnly = true),
        DELETE_MESSAGES("Delete messages"),
        INVITE_USERS("Invite users"),
        RESTRICT_MEMBERS("Restrict members"),
        PIN_MESSAGES("Pin messages", groupOnly = true),
        MANAGE_TOPICS("Manage topics", groupOnly = true),
        PROMOTE_MEMBERS("Add new admins"),
        MANAGE_VIDEO_CHATS("Manage video chats"),
        POST_STORIES("Post stories", channelOnly = true),
        EDIT_STORIES("Edit stories", channelOnly = true),
        DELETE_STORIES("Delete stories", channelOnly = true),
        MANAGE_DIRECT_MESSAGES("Manage direct messages", channelOnly = true),
        MANAGE_TAGS("Manage member tags", groupOnly = true),
        SEND_WELCOME_MESSAGES("Send welcome messages", groupOnly = true),
        IS_ANONYMOUS("Remain anonymous", groupOnly = true),
        ;

        fun appliesTo(isChannel: Boolean): Boolean = if (isChannel) !groupOnly else !channelOnly
    }

    /**
     * Mirror of `TdApi.ChatAdministratorRights` with one boolean per
     * [AdminRightKey] in enum order.
     */
    data class AdminRights(val granted: List<Boolean>) {
        init {
            require(granted.size == AdminRightKey.values().size) {
                "AdminRights needs one flag per AdminRightKey"
            }
        }

        fun isGranted(key: AdminRightKey): Boolean = granted[key.ordinal]

        fun withRight(
            key: AdminRightKey,
            value: Boolean,
        ): AdminRights =
            copy(
                granted =
                    granted.mapIndexed { index, current ->
                        if (index == key.ordinal) value else current
                    },
            )

        /**
         * Clamps these rights so no flag is granted unless [callerRights]
         * also holds it and the flag applies to the chat kind.
         */
        fun clampTo(
            callerRights: AdminRights,
            isChannel: Boolean,
        ): AdminRights =
            AdminRights(
                AdminRightKey.values().mapIndexed { index, key ->
                    key.appliesTo(isChannel) && granted[index] && callerRights.granted[index]
                },
            )

        fun hasAnyRight(): Boolean = granted.any { it }

        companion object {
            fun empty(): AdminRights = AdminRights(List(AdminRightKey.values().size) { false })

            fun creatorDefaultRights(isChannel: Boolean): AdminRights =
                AdminRights(
                    AdminRightKey.values().map { key -> key.appliesTo(isChannel) },
                )
        }
    }

    /** Why promoting/editing/demoting an admin cannot proceed, or null when allowed. */
    fun refusalReason(
        selfStatus: GroupInfoEditPolicy.SelfStatus,
        adminCanPromoteMembers: Boolean,
        isSupergroup: Boolean,
        targetIsCreator: Boolean,
        targetIsSelf: Boolean,
        targetIsAdmin: Boolean,
        targetCanBeEdited: Boolean,
    ): String? =
        when {
            !isSupergroup ->
                "Granular admin rights only work in supergroups and channels, not basic groups"
            targetIsSelf -> "You cannot edit your own admin rights"
            targetIsCreator -> "The group owner's rights cannot be changed"
            selfStatus != GroupInfoEditPolicy.SelfStatus.CREATOR &&
                !(selfStatus == GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR && adminCanPromoteMembers) ->
                "You need the Add new admins permission to manage administrators"
            targetIsAdmin && !targetCanBeEdited ->
                "You cannot edit an administrator promoted by another admin"
            else -> null
        }

    /** Returns only the rights applicable to the chat kind that the caller possesses. */
    fun editableKeys(
        callerRights: AdminRights,
        isChannel: Boolean,
    ): List<AdminRightKey> =
        AdminRightKey.values().filter { key ->
            key.appliesTo(isChannel) && callerRights.isGranted(key)
        }

    fun rightMenuLabel(
        key: AdminRightKey,
        granted: Boolean,
    ): String = "${if (granted) "✅" else "🚫"} ${key.label}"

    fun customTitleRowLabel(title: String): String {
        val trimmed = title.trim()
        return if (trimmed.isEmpty()) {
            "🏷️ Custom title: None..."
        } else {
            "🏷️ Custom title: $trimmed..."
        }
    }

    /** Trimmed custom title (empty clears it), or null if it exceeds 16 chars. */
    fun cleanCustomTitle(raw: String): String? = raw.trim().takeIf { it.length <= MAX_CUSTOM_TITLE_LENGTH }
}
