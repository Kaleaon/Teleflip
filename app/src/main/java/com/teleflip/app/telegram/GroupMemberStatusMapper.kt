package com.teleflip.app.telegram

import com.teleflip.app.model.AdminRightsPolicy
import com.teleflip.app.model.GroupInfoEditPolicy
import com.teleflip.app.model.MemberModerationContext
import org.drinkless.tdlib.TdApi

/**
 * Pure conversion helpers between TeleFlip moderation policy models and
 * TDLib `TdApi.ChatPermissions`, `TdApi.ChatAdministratorRights`, and
 * `TdApi.ChatMemberStatus` instances.
 */
internal object GroupMemberStatusMapper {
    fun selfStatusOf(status: TdApi.ChatMemberStatus): GroupInfoEditPolicy.SelfStatus =
        when (status) {
            is TdApi.ChatMemberStatusCreator -> GroupInfoEditPolicy.SelfStatus.CREATOR
            is TdApi.ChatMemberStatusAdministrator -> GroupInfoEditPolicy.SelfStatus.ADMINISTRATOR
            is TdApi.ChatMemberStatusMember -> GroupInfoEditPolicy.SelfStatus.MEMBER
            else -> GroupInfoEditPolicy.SelfStatus.OTHER
        }

    fun memberPermissionsOf(permissions: TdApi.ChatPermissions?): GroupInfoEditPolicy.MemberPermissions {
        val p = permissions ?: TdApi.ChatPermissions()
        return GroupInfoEditPolicy.MemberPermissions(
            listOf(
                p.canSendBasicMessages,
                p.canSendAudios,
                p.canSendDocuments,
                p.canSendPhotos,
                p.canSendVideos,
                p.canSendVideoNotes,
                p.canSendVoiceNotes,
                p.canSendPolls,
                p.canSendOtherMessages,
                p.canAddLinkPreviews,
                p.canReactToMessages,
                p.canEditTag,
                p.canChangeInfo,
                p.canInviteUsers,
                p.canPinMessages,
                p.canCreateTopics,
            ),
        )
    }

    fun tdPermissionsOf(permissions: GroupInfoEditPolicy.MemberPermissions): TdApi.ChatPermissions {
        fun allowed(key: GroupInfoEditPolicy.PermissionKey) = permissions.isAllowed(key)
        return TdApi.ChatPermissions().apply {
            canSendBasicMessages = allowed(GroupInfoEditPolicy.PermissionKey.SEND_MESSAGES)
            canSendAudios = allowed(GroupInfoEditPolicy.PermissionKey.SEND_AUDIOS)
            canSendDocuments = allowed(GroupInfoEditPolicy.PermissionKey.SEND_DOCUMENTS)
            canSendPhotos = allowed(GroupInfoEditPolicy.PermissionKey.SEND_PHOTOS)
            canSendVideos = allowed(GroupInfoEditPolicy.PermissionKey.SEND_VIDEOS)
            canSendVideoNotes = allowed(GroupInfoEditPolicy.PermissionKey.SEND_VIDEO_NOTES)
            canSendVoiceNotes = allowed(GroupInfoEditPolicy.PermissionKey.SEND_VOICE_NOTES)
            canSendPolls = allowed(GroupInfoEditPolicy.PermissionKey.SEND_POLLS)
            canSendOtherMessages = allowed(GroupInfoEditPolicy.PermissionKey.SEND_OTHER)
            canAddLinkPreviews = allowed(GroupInfoEditPolicy.PermissionKey.ADD_LINK_PREVIEWS)
            canReactToMessages = allowed(GroupInfoEditPolicy.PermissionKey.REACT)
            canEditTag = allowed(GroupInfoEditPolicy.PermissionKey.EDIT_TAG)
            canChangeInfo = allowed(GroupInfoEditPolicy.PermissionKey.CHANGE_INFO)
            canInviteUsers = allowed(GroupInfoEditPolicy.PermissionKey.INVITE_USERS)
            canPinMessages = allowed(GroupInfoEditPolicy.PermissionKey.PIN_MESSAGES)
            canCreateTopics = allowed(GroupInfoEditPolicy.PermissionKey.CREATE_TOPICS)
        }
    }

    fun adminRightsOf(rights: TdApi.ChatAdministratorRights?): AdminRightsPolicy.AdminRights {
        val r = rights ?: TdApi.ChatAdministratorRights()
        return AdminRightsPolicy.AdminRights(
            listOf(
                r.canManageChat,
                r.canChangeInfo,
                r.canPostMessages,
                r.canEditMessages,
                r.canDeleteMessages,
                r.canInviteUsers,
                r.canRestrictMembers,
                r.canPinMessages,
                r.canManageTopics,
                r.canPromoteMembers,
                r.canManageVideoChats,
                r.canPostStories,
                r.canEditStories,
                r.canDeleteStories,
                r.canManageDirectMessages,
                r.canManageTags,
                r.canSendWelcomeMessages,
                r.isAnonymous,
            ),
        )
    }

    fun tdAdminRightsOf(rights: AdminRightsPolicy.AdminRights): TdApi.ChatAdministratorRights {
        fun granted(key: AdminRightsPolicy.AdminRightKey) = rights.isGranted(key)
        return TdApi.ChatAdministratorRights().apply {
            canManageChat = granted(AdminRightsPolicy.AdminRightKey.MANAGE_CHAT)
            canChangeInfo = granted(AdminRightsPolicy.AdminRightKey.CHANGE_INFO)
            canPostMessages = granted(AdminRightsPolicy.AdminRightKey.POST_MESSAGES)
            canEditMessages = granted(AdminRightsPolicy.AdminRightKey.EDIT_MESSAGES)
            canDeleteMessages = granted(AdminRightsPolicy.AdminRightKey.DELETE_MESSAGES)
            canInviteUsers = granted(AdminRightsPolicy.AdminRightKey.INVITE_USERS)
            canRestrictMembers = granted(AdminRightsPolicy.AdminRightKey.RESTRICT_MEMBERS)
            canPinMessages = granted(AdminRightsPolicy.AdminRightKey.PIN_MESSAGES)
            canManageTopics = granted(AdminRightsPolicy.AdminRightKey.MANAGE_TOPICS)
            canPromoteMembers = granted(AdminRightsPolicy.AdminRightKey.PROMOTE_MEMBERS)
            canManageVideoChats = granted(AdminRightsPolicy.AdminRightKey.MANAGE_VIDEO_CHATS)
            canPostStories = granted(AdminRightsPolicy.AdminRightKey.POST_STORIES)
            canEditStories = granted(AdminRightsPolicy.AdminRightKey.EDIT_STORIES)
            canDeleteStories = granted(AdminRightsPolicy.AdminRightKey.DELETE_STORIES)
            canManageDirectMessages = granted(AdminRightsPolicy.AdminRightKey.MANAGE_DIRECT_MESSAGES)
            canManageTags = granted(AdminRightsPolicy.AdminRightKey.MANAGE_TAGS)
            canSendWelcomeMessages = granted(AdminRightsPolicy.AdminRightKey.SEND_WELCOME_MESSAGES)
            isAnonymous = granted(AdminRightsPolicy.AdminRightKey.IS_ANONYMOUS)
        }
    }

    fun callerAdminRightsOf(
        selfStatus: TdApi.ChatMemberStatus,
        isChannel: Boolean,
    ): AdminRightsPolicy.AdminRights? =
        when (selfStatus) {
            is TdApi.ChatMemberStatusCreator -> AdminRightsPolicy.AdminRights.creatorDefaultRights(isChannel)
            is TdApi.ChatMemberStatusAdministrator -> adminRightsOf(selfStatus.rights)
            else -> null
        }

    fun buildRestrictedStatus(
        permissions: GroupInfoEditPolicy.MemberPermissions,
        restrictedUntilDate: Int,
        isMember: Boolean = true,
    ): TdApi.ChatMemberStatusRestricted =
        TdApi.ChatMemberStatusRestricted(
            isMember,
            restrictedUntilDate.coerceAtLeast(0),
            tdPermissionsOf(permissions),
        )

    fun buildBannedStatus(bannedUntilDate: Int): TdApi.ChatMemberStatusBanned = TdApi.ChatMemberStatusBanned(bannedUntilDate.coerceAtLeast(0))

    fun buildAdministratorStatus(rights: AdminRightsPolicy.AdminRights): TdApi.ChatMemberStatusAdministrator {
        return TdApi.ChatMemberStatusAdministrator(true, tdAdminRightsOf(rights))
    }

    fun buildModerationContext(
        chat: TdApi.Chat,
        meUserId: Long,
        self: TdApi.ChatMember,
        targetUserId: Long,
        target: TdApi.ChatMember,
    ): MemberModerationContext {
        val supergroup = chat.type as? TdApi.ChatTypeSupergroup
        val isSupergroup = supergroup != null
        val isChannel = supergroup?.isChannel == true
        val targetStatus = target.status
        val restrictedStatus = targetStatus as? TdApi.ChatMemberStatusRestricted
        val adminStatus = targetStatus as? TdApi.ChatMemberStatusAdministrator
        val targetPermissions =
            if (restrictedStatus != null) {
                memberPermissionsOf(restrictedStatus.permissions)
            } else {
                memberPermissionsOf(chat.permissions)
            }
        return MemberModerationContext(
            isSupergroup = isSupergroup,
            isChannel = isChannel,
            selfStatus = selfStatusOf(self.status),
            selfAdminRights = callerAdminRightsOf(self.status, isChannel),
            targetIsSelf = targetUserId == meUserId,
            targetIsCreator = targetStatus is TdApi.ChatMemberStatusCreator,
            targetIsAdmin = adminStatus != null,
            targetIsRestricted = restrictedStatus != null,
            targetCanBeEdited = adminStatus?.canBeEdited ?: true,
            targetPermissions = targetPermissions,
            targetRestrictedUntilDate = restrictedStatus?.restrictedUntilDate ?: 0,
            targetAdminRights = adminStatus?.let { adminRightsOf(it.rights) },
            targetCustomTitle = target.tag.orEmpty(),
        )
    }
}
